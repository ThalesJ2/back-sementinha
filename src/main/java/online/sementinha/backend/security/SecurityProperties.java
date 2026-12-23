package online.sementinha.backend.security;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("sementinha.security")
public record SecurityProperties(String jwtSecret, Duration tokenTtl, Duration customerTokenTtl, List<String> allowedOrigins,
		FirstAdmin firstAdmin) {

	public SecurityProperties {
		if (jwtSecret == null || jwtSecret.getBytes(StandardCharsets.UTF_8).length < 32) {
			throw new IllegalStateException("JWT_SECRET precisa ter pelo menos 32 caracteres (openssl rand -base64 48)");
		}
		allowedOrigins = allowedOrigins == null ? List.of() : List.copyOf(allowedOrigins);
	}

	public record FirstAdmin(String name, String email, String password) {
	}

	/** Um record imprime tudo; este nao pode mostrar segredo no log. */
	@Override
	public String toString() {
		return "SecurityProperties[tokenTtl=" + tokenTtl + ", customerTokenTtl=" + customerTokenTtl + ", allowedOrigins=" + allowedOrigins + "]";
	}
}
