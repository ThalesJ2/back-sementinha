package online.sementinha.backend.downloads;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;

import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import io.swagger.v3.oas.annotations.media.Schema;

import online.sementinha.backend.shared.ApiException;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * O link que baixa o ZIP de uma compra. Leva so o pedido e o prazo, assinados:
 * ninguem monta um, nem estica o prazo, sem a chave do servidor.
 */
@Component
public class DownloadLinks {

	private static final String ALGORITHM = "HmacSHA256";
	private static final int DATA_BYTES = 24;
	private static final int TOKEN_BYTES = DATA_BYTES + 32;

	private final ProductFiles files;
	private final DownloadProperties properties;
	private final Clock clock;
	private final SecretKey key;

	public DownloadLinks(ProductFiles files, DownloadProperties properties, SecretKey jwtKey, Clock clock) {
		this.files = files;
		this.properties = properties;
		this.clock = clock;
		// Chave propria, tirada da principal: assinatura de link nunca serve como login.
		this.key = new SecretKeySpec(sign(jwtKey, "sementinha:download".getBytes(StandardCharsets.UTF_8)), ALGORITHM);
	}

	@Schema(description = "O ZIP da compra. Peça o pedido de novo para receber um link novo.")
	public record Download(
			@Schema(description = "Página de download, neste servidor. É o link para mostrar ou enviar.", example = "/baixar/#AbC123") String path,
			@Schema(example = "kit-de-ferias.zip") String fileName, long sizeBytes,
			@Schema(description = "Quando este link para de funcionar.") Instant expiresAt) {
	}

	/** Vazio quando o produto nao tem ZIP. Quem chama ja conferiu se a compra vale. */
	public Optional<Download> create(UUID orderId, UUID productId) {
		return files.find(productId).map(file -> {
			Instant expiresAt = Instant.ofEpochSecond(clock.instant().plus(properties.linkTtl()).getEpochSecond());
			// Depois do #, o navegador nao manda o token na visita: previa de mensagem nao gasta download.
			return new Download("/baixar/#" + token(orderId, expiresAt), file.name(), file.sizeBytes(), expiresAt);
		});
	}

	record Ticket(UUID orderId, Instant expiresAt) {
	}

	Ticket read(String token) {
		byte[] bytes;
		try {
			bytes = Base64.getUrlDecoder().decode(token);
		}
		catch (IllegalArgumentException notBase64) {
			throw invalid();
		}
		if (bytes.length != TOKEN_BYTES || !MessageDigest.isEqual(sign(key, Arrays.copyOf(bytes, DATA_BYTES)),
				Arrays.copyOfRange(bytes, DATA_BYTES, TOKEN_BYTES))) {
			throw invalid();
		}
		ByteBuffer data = ByteBuffer.wrap(bytes);
		Ticket ticket = new Ticket(new UUID(data.getLong(), data.getLong()), Instant.ofEpochSecond(data.getLong()));
		if (!clock.instant().isBefore(ticket.expiresAt())) {
			throw new ApiException(HttpStatus.GONE, "LINK_VENCIDO", "Este link venceu. Pegue um novo em Minha conta.");
		}
		return ticket;
	}

	private String token(UUID orderId, Instant expiresAt) {
		byte[] data = ByteBuffer.allocate(DATA_BYTES).putLong(orderId.getMostSignificantBits())
				.putLong(orderId.getLeastSignificantBits()).putLong(expiresAt.getEpochSecond()).array();
		return Base64.getUrlEncoder().withoutPadding().encodeToString(
				ByteBuffer.allocate(TOKEN_BYTES).put(data).put(sign(key, data)).array());
	}

	private static byte[] sign(SecretKey key, byte[] data) {
		try {
			Mac mac = Mac.getInstance(ALGORITHM);
			mac.init(key);
			return mac.doFinal(data);
		}
		catch (GeneralSecurityException impossible) {
			throw new IllegalStateException(impossible);
		}
	}

	private static ApiException invalid() {
		return new ApiException(HttpStatus.NOT_FOUND, "LINK_INVALIDO", "Este link não existe. Confira se ele foi copiado inteiro.");
	}
}
