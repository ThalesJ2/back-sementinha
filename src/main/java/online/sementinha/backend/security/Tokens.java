package online.sementinha.backend.security;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Component;

/** O token de quem entrou, do painel ou da conta do cliente. */
@Component
public class Tokens {

	public enum Role {
		ADMIN, CUSTOMER
	}

	static final String ISSUER = "sementinha-backend";
	private static final String VERSION = "ver";
	private static final String ROLE = "role";

	private final JwtEncoder encoder;
	private final Clock clock;

	public Tokens(JwtEncoder encoder, Clock clock) {
		this.encoder = encoder;
		this.clock = clock;
	}

	/** @param version numero guardado na pessoa: quando ele aumenta, os tokens antigos param de valer */
	public String issue(Role role, UUID id, int version, Duration ttl) {
		Instant now = clock.instant();
		JwtClaimsSet claims = JwtClaimsSet.builder().issuer(ISSUER).subject(id.toString()).issuedAt(now)
				.expiresAt(now.plus(ttl)).claim(VERSION, version).claim(ROLE, role.name()).build();
		return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
				.getTokenValue();
	}

	static Role role(Jwt jwt) {
		String role = jwt.getClaimAsString(ROLE);
		for (Role known : Role.values()) {
			if (known.name().equals(role)) {
				return known;
			}
		}
		return null;
	}

	static int version(Jwt jwt) {
		return jwt.getClaim(VERSION) instanceof Number version ? version.intValue() : -1;
	}

	/** null sem login ou quando quem esta logado e um admin. */
	public static UUID customerId(Jwt jwt) {
		return jwt != null && role(jwt) == Role.CUSTOMER ? UUID.fromString(jwt.getSubject()) : null;
	}
}
