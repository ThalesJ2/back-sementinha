package online.sementinha.backend.drawings;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.zip.GZIPInputStream;

import online.sementinha.backend.shared.ApiException;

import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/** A arte de cada desenho. Os nomes e formatos sao os que o aplicativo ja le. */
@Component
public class DrawingFiles {

	/** A miniatura do catalogo: o unico arquivo que todo mundo ve. */
	public static final String COVER = "capa.webp";
	static final String MAP = "mapa.raw";
	private static final String COMPRESSED_MAP = "mapa.bin";
	private static final String AREAS = "areas.json";
	static final List<String> NAMES = List.of(COVER, "linhas.webp", COMPRESSED_MAP, MAP, AREAS);
	private static final int MAX_BYTES = 2 * 1024 * 1024;

	private final JdbcClient jdbc;
	private final JsonMapper json;

	public DrawingFiles(JdbcClient jdbc, JsonMapper json) {
		this.jdbc = jdbc;
		this.json = json;
	}

	public record Info(UUID drawingId, String name, int sizeBytes, String sha256) {
	}

	Map<UUID, List<Info>> all() {
		return jdbc.sql("select drawing_id, name, size_bytes, sha256 from drawing_files order by name").query(Info.class)
				.list().stream().collect(Collectors.groupingBy(Info::drawingId));
	}

	List<Info> of(UUID drawingId) {
		return jdbc.sql("select drawing_id, name, size_bytes, sha256 from drawing_files where drawing_id = :id order by name")
				.param("id", drawingId).query(Info.class).list();
	}

	Optional<Info> find(UUID drawingId, String name) {
		return of(drawingId).stream().filter(file -> file.name().equals(name)).findFirst();
	}

	byte[] read(UUID drawingId, String name) {
		return jdbc.sql("select content from drawing_files where drawing_id = :id and name = :name")
				.param("id", drawingId).param("name", name).query((row, index) -> row.getBytes(1)).single();
	}

	/** @return true quando o mapa das areas mudou, e a pintura ja salva nos aparelhos nao serve mais */
	boolean save(UUID drawingId, Map<String, byte[]> files) {
		files.forEach(this::check);
		Map<String, byte[]> after = new HashMap<>(files);
		for (String map : List.of(MAP, COMPRESSED_MAP)) {
			if (!after.containsKey(map) && find(drawingId, map).isPresent()) {
				after.put(map, read(drawingId, map));
			}
		}
		if (after.containsKey(MAP) && after.containsKey(COMPRESSED_MAP)
				&& !Arrays.equals(after.get(MAP), unzip(after.get(COMPRESSED_MAP), after.get(MAP).length))) {
			throw ApiException.invalid("mapa.bin e mapa.raw são de desenhos diferentes: envie os dois juntos.");
		}
		Optional<Info> oldMap = find(drawingId, MAP);
		files.forEach((name, content) -> jdbc.sql("""
				insert into drawing_files (drawing_id, name, content, size_bytes, sha256) values (:id, :name, :content, :size, :sha)
				on conflict (drawing_id, name) do update set content = excluded.content, size_bytes = excluded.size_bytes, sha256 = excluded.sha256""")
				.param("id", drawingId).param("name", name).param("content", content).param("size", content.length)
				.param("sha", sha256(content)).update());
		return oldMap.isPresent() && !oldMap.equals(find(drawingId, MAP));
	}

	static MediaType type(String name) {
		if (name.endsWith(".webp")) {
			return MediaType.parseMediaType("image/webp");
		}
		return name.equals(AREAS) ? MediaType.APPLICATION_JSON : MediaType.APPLICATION_OCTET_STREAM;
	}

	private void check(String name, byte[] content) {
		if (!NAMES.contains(name)) {
			throw ApiException.invalid("Arquivo desconhecido. Os nomes são: " + String.join(", ", NAMES) + ".");
		}
		if (content.length > MAX_BYTES || !looksRight(name, content)) {
			throw ApiException.invalid(name + " está vazio, com mais de 2 MB ou em outro formato.");
		}
	}

	private boolean looksRight(String name, byte[] content) {
		if (name.endsWith(".webp")) {
			return content.length > 12 && "RIFF".equals(ascii(content, 0)) && "WEBP".equals(ascii(content, 8));
		}
		return switch (name) {
			case COMPRESSED_MAP -> content.length > 2 && content[0] == 0x1f && content[1] == (byte) 0x8b;
			case MAP -> content.length >= 8 && content.length % 2 == 0;
			default -> isAreas(content);
		};
	}

	private boolean isAreas(byte[] content) {
		try {
			return json.readTree(content).path("areas").isContainer();
		}
		catch (JacksonException notJson) {
			return false;
		}
	}

	private static String ascii(byte[] content, int from) {
		return new String(content, from, 4, StandardCharsets.US_ASCII);
	}

	/** Le so um byte alem do esperado: um arquivo malicioso nao enche a memoria. */
	private static byte[] unzip(byte[] content, int expected) {
		try (GZIPInputStream stream = new GZIPInputStream(new ByteArrayInputStream(content))) {
			return stream.readNBytes(expected + 1);
		}
		catch (IOException broken) {
			throw ApiException.invalid("mapa.bin está corrompido.");
		}
	}

	private static String sha256(byte[] content) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
		}
		catch (NoSuchAlgorithmException impossible) {
			throw new IllegalStateException(impossible);
		}
	}
}
