package online.sementinha.backend.customers;

import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import online.sementinha.backend.shared.ApiException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

/**
 * Confere o ID token do Google: assinatura, validade, emissor e se foi feito para a Sementinha.
 * https://developers.google.com/identity/gsi/web/guides/verify-google-id-token
 */
@Component
public class GoogleIdentity {

	private static final Logger LOGGER = LoggerFactory.getLogger(GoogleIdentity.class);
	private static final Set<String> ISSUERS = Set.of("https://accounts.google.com", "accounts.google.com");

	private final GoogleProperties properties;
	private final NimbusJwtDecoder decoder;

	public GoogleIdentity(GoogleProperties properties) {
		this.properties = properties;
		SimpleClientHttpRequestFactory http = new SimpleClientHttpRequestFactory();
		http.setConnectTimeout(Duration.ofSeconds(5));
		http.setReadTimeout(Duration.ofSeconds(5));
		this.decoder = NimbusJwtDecoder.withJwkSetUri(properties.keysUrl()).restOperations(new RestTemplate(http)).build();
		this.decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(new JwtTimestampValidator(),
				new JwtClaimValidator<Object>("iss", issuer -> issuer != null && ISSUERS.contains(issuer.toString())),
				new JwtClaimValidator<List<String>>("aud", audience -> audience != null
						&& !Collections.disjoint(audience, properties.clientIds()))));
	}

	/** @param emailTrusted o Google garante que a pessoa e dona do e-mail (Gmail ou Workspace) */
	public record Person(String sub, String email, boolean emailTrusted, String name) {
	}

	public Person verify(String credential) {
		if (properties.clientIds().isEmpty()) {
			throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "GOOGLE_NAO_CONFIGURADO",
					"O login com Google ainda não está ligado.");
		}
		Jwt token;
		try {
			token = decoder.decode(credential);
		}
		catch (BadJwtException invalid) {
			LOGGER.warn("[google] login recusado: {}", invalid.getMessage());
			throw new ApiException(HttpStatus.UNAUTHORIZED, "LOGIN_GOOGLE_INVALIDO",
					"Não foi possível entrar com o Google. Tente de novo.");
		}
		catch (JwtException unavailable) {
			LOGGER.error("[google] sem as chaves do Google: {}", unavailable.getMessage());
			throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "GOOGLE_INDISPONIVEL",
					"O Google não respondeu. Tente de novo em instantes.");
		}
		String email = token.getClaimAsString("email");
		if (email == null || !Boolean.TRUE.equals(token.getClaimAsBoolean("email_verified"))) {
			throw new ApiException(HttpStatus.UNAUTHORIZED, "EMAIL_NAO_CONFIRMADO",
					"Confirme o e-mail da sua conta Google e tente de novo.");
		}
		email = email.strip().toLowerCase(Locale.ROOT);
		boolean trusted = email.endsWith("@gmail.com") || token.getClaimAsString("hd") != null;
		String name = token.getClaimAsString("name");
		return new Person(token.getSubject(), email, trusted, name(name, email));
	}

	static String name(String name, String email) {
		String value = name == null || name.isBlank() ? email.substring(0, email.indexOf('@')) : name.strip();
		return value.length() > 120 ? value.substring(0, 120) : value;
	}
}
