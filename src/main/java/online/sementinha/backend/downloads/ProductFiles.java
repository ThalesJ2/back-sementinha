package online.sementinha.backend.downloads;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.zip.ZipFile;

import online.sementinha.backend.shared.ApiException;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** O ZIP de cada produto, guardado no banco em partes. */
@Component
public class ProductFiles {

	private static final int PART_BYTES = 1024 * 1024;
	private static final int MAX_NAME = 120;
	private static final String SELECT = "select id, product_id, name, size_bytes, updated_at from product_files";

	private final JdbcClient jdbc;
	private final TransactionTemplate transaction;
	private final DownloadProperties properties;
	private final Clock clock;

	public ProductFiles(JdbcClient jdbc, PlatformTransactionManager transactions, DownloadProperties properties,
			Clock clock) {
		this.jdbc = jdbc;
		this.transaction = new TransactionTemplate(transactions);
		this.properties = properties;
		this.clock = clock;
	}

	public record Info(UUID id, UUID productId, String name, long sizeBytes, Instant updatedAt) {
	}

	public Map<UUID, Info> all() {
		return jdbc.sql(SELECT).query(ProductFiles::row).list().stream()
				.collect(Collectors.toMap(Info::productId, Function.identity()));
	}

	public Optional<Info> find(UUID productId) {
		return jdbc.sql(SELECT + " where product_id = :product").param("product", productId).query(ProductFiles::row)
				.optional();
	}

	/** Troca o ZIP do produto. O novo so entra depois de chegar inteiro e abrir. */
	void save(UUID productId, String name, InputStream content) throws IOException {
		String safeName = safeName(name);
		Path received = Files.createTempFile("sementinha-", ".zip");
		try {
			long size = receive(content, received);
			requireZip(received);
			transaction.executeWithoutResult(status -> store(productId, safeName, size, received));
		}
		finally {
			Files.deleteIfExists(received);
		}
	}

	void delete(UUID productId) {
		jdbc.sql("delete from product_files where product_id = :product").param("product", productId).update();
	}

	/** Le uma parte por vez e nao segura conexao com o banco enquanto a pessoa baixa. */
	InputStream open(Info file) {
		return new Parts(file);
	}

	private long receive(InputStream content, Path target) throws IOException {
		long max = properties.maxSize().toBytes();
		long size = 0;
		try (OutputStream out = Files.newOutputStream(target)) {
			byte[] buffer = new byte[64 * 1024];
			for (int read; (read = content.read(buffer)) != -1;) {
				size += read;
				if (size > max) {
					throw new ApiException(HttpStatus.CONTENT_TOO_LARGE, "ARQUIVO_GRANDE",
							"O ZIP pode ter até " + properties.maxSize().toMegabytes() + " MB.");
				}
				out.write(buffer, 0, read);
			}
		}
		return size;
	}

	/** O indice do ZIP fica no fim: se abre, nao chegou cortado. */
	private static void requireZip(Path file) {
		try (ZipFile zip = new ZipFile(file.toFile())) {
			if (zip.size() > 0) {
				return;
			}
		}
		catch (IOException notZip) {
			// Mesma resposta do ZIP vazio.
		}
		throw ApiException.invalid("O arquivo não é um ZIP válido, está vazio ou chegou incompleto.");
	}

	private void store(UUID productId, String name, long size, Path file) {
		// Dois envios ao mesmo tempo para o mesmo produto entram em fila.
		jdbc.sql("select id from products where id = :product for update").param("product", productId).query(UUID.class)
				.optional().orElseThrow(() -> ApiException.notFound("Produto não encontrado."));
		// Id novo a cada troca: quem estava baixando o antigo recebe erro, nunca metade de cada um.
		delete(productId);
		UUID id = UUID.randomUUID();
		jdbc.sql("insert into product_files (id, product_id, name, size_bytes, updated_at) values (:id, :product, :name, :size, :now)")
				.param("id", id).param("product", productId).param("name", name).param("size", size)
				.param("now", Timestamp.from(clock.instant())).update();
		try (InputStream in = Files.newInputStream(file)) {
			int part = 0;
			for (byte[] content; (content = in.readNBytes(PART_BYTES)).length > 0; part++) {
				jdbc.sql("insert into product_file_parts (file_id, part, content) values (:id, :part, :content)")
						.param("id", id).param("part", part).param("content", content).update();
			}
		}
		catch (IOException failure) {
			throw new java.io.UncheckedIOException(failure);
		}
	}

	private static String safeName(String name) {
		String safe = name.strip().replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "-");
		if (!safe.toLowerCase(java.util.Locale.ROOT).endsWith(".zip") || safe.length() < 5 || safe.length() > MAX_NAME) {
			throw ApiException.invalid("O nome do arquivo precisa terminar em .zip e ter até " + MAX_NAME + " letras.");
		}
		return safe;
	}

	private static Info row(ResultSet row, int index) throws SQLException {
		return new Info(row.getObject("id", UUID.class), row.getObject("product_id", UUID.class), row.getString("name"),
				row.getLong("size_bytes"), row.getTimestamp("updated_at").toInstant());
	}

	private final class Parts extends InputStream {

		private final Info file;
		private byte[] current = new byte[0];
		private int position;
		private int next;
		private long delivered;

		private Parts(Info file) {
			this.file = file;
		}

		@Override
		public int read() throws IOException {
			byte[] one = new byte[1];
			return read(one, 0, 1) == -1 ? -1 : one[0] & 0xff;
		}

		@Override
		public int read(byte[] target, int offset, int length) throws IOException {
			if (length == 0) {
				return 0;
			}
			if (position == current.length) {
				if (delivered == file.sizeBytes()) {
					return -1;
				}
				current = jdbc.sql("select content from product_file_parts where file_id = :id and part = :part")
						.param("id", file.id()).param("part", next++).query((row, index) -> row.getBytes(1)).optional()
						.orElseThrow(() -> new IOException("o arquivo foi trocado durante o download"));
				position = 0;
			}
			int read = Math.min(length, current.length - position);
			System.arraycopy(current, position, target, offset, read);
			position += read;
			delivered += read;
			return read;
		}
	}
}
