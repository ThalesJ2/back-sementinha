package online.sementinha.backend.woovi;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

/** Confere o {@code x-webhook-signature}: RSA + SHA-256 sobre os bytes exatos do corpo. */
public class WebhookSignature {

	private final PublicKey key;

	/** @param publicKey PEM em base64, como a Woovi publica */
	public WebhookSignature(String publicKey) {
		try {
			String pem = new String(Base64.getMimeDecoder().decode(publicKey), StandardCharsets.US_ASCII);
			byte[] der = Base64.getMimeDecoder().decode(pem.replaceAll("-----[A-Z ]+-----", ""));
			this.key = KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(der));
		}
		catch (GeneralSecurityException | IllegalArgumentException invalid) {
			throw new IllegalStateException("WOOVI_WEBHOOK_PUBLIC_KEY invalida", invalid);
		}
	}

	public boolean matches(byte[] body, String signature) {
		if (signature == null || signature.isBlank()) {
			return false;
		}
		try {
			Signature verifier = Signature.getInstance("SHA256withRSA");
			verifier.initVerify(key);
			verifier.update(body);
			return verifier.verify(Base64.getDecoder().decode(signature.strip()));
		}
		catch (GeneralSecurityException | IllegalArgumentException invalid) {
			return false;
		}
	}
}
