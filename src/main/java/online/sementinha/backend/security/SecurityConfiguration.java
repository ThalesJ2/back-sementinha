package online.sementinha.backend.security;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import jakarta.servlet.DispatcherType;

import online.sementinha.backend.customers.Customer;
import online.sementinha.backend.customers.CustomerRepository;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

@Configuration(proxyBeanMethods = false)
public class SecurityConfiguration {

	/** O painel e o Swagger so rodam scripts deste servidor. O Swagger usa estilos na propria pagina. */
	private static final String CSP = "default-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data: https:; "
			+ "frame-ancestors 'none'; base-uri 'none'; form-action 'self'";

	/** A pagina da conta tambem carrega o botao do Google, com as excecoes que ele pede e nenhuma outra:
	 * https://developers.google.com/identity/gsi/web/guides/get-google-api-clientid */
	private static final String CSP_GOOGLE = CSP.replace("style-src 'self' 'unsafe-inline'",
			"style-src 'self' 'unsafe-inline' https://accounts.google.com/gsi/style")
			+ "; script-src 'self' https://accounts.google.com/gsi/client; frame-src https://accounts.google.com/gsi/; "
			+ "connect-src 'self' https://accounts.google.com/gsi/";

	@Bean
	SecurityFilterChain securityFilterChain(HttpSecurity http, AdminRepository admins, CustomerRepository customers,
			UrlBasedCorsConfigurationSource cors) throws Exception {
		AuthenticationEntryPoint unauthorized = (request, response, exception) -> problem(response,
				HttpStatus.UNAUTHORIZED, "NAO_AUTENTICADO", "Entre de novo.");
		http
				.cors(configurer -> configurer.configurationSource(cors))
				// Sem cookies: o token vai no cabecalho, entao nao ha o que um site de fora aproveitar.
				.csrf(AbstractHttpConfigurer::disable)
				.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
				.headers(headers -> headers.addHeaderWriter((request, response) -> {
					boolean account = request.getRequestURI().startsWith("/conta");
					response.setHeader("Content-Security-Policy", account ? CSP_GOOGLE : CSP);
					if (account) {
						// O Google exige para funcionar em http://localhost; em https o navegador manda so a origem.
						response.setHeader("Referrer-Policy", request.isSecure() ? "strict-origin-when-cross-origin"
								: "no-referrer-when-downgrade");
					}
				}))
				.authorizeHttpRequests(requests -> requests
						.dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
						.requestMatchers("/api/v1/public/**", "/api/v1/dev/**").permitAll()
						.requestMatchers(HttpMethod.POST, "/api/v1/auth/login", "/api/v1/customer/auth/google",
								"/api/v1/webhooks/woovi").permitAll()
						// Quem pode baixar cada arquivo e decidido no DrawingController.
						.requestMatchers(HttpMethod.GET, "/api/v1/drawings/**").permitAll()
						.requestMatchers(HttpMethod.GET, "/", "/painel", "/painel/**", "/conta", "/conta/**",
								"/baixar", "/baixar/**", "/rastreio.js", "/actuator/health",
								"/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
						.requestMatchers("/api/v1/admin/**", "/api/v1/auth/**").hasAuthority("ADMIN")
						.requestMatchers("/api/v1/customer/**").hasAuthority("CUSTOMER")
						.anyRequest().denyAll())
				.exceptionHandling(errors -> errors
						.authenticationEntryPoint(unauthorized)
						.accessDeniedHandler((request, response, exception) -> problem(response, HttpStatus.FORBIDDEN,
								"SEM_PERMISSAO", "Sem permissão.")))
				.oauth2ResourceServer(oauth2 -> oauth2
						.authenticationEntryPoint(unauthorized)
						.jwt(jwt -> jwt.jwtAuthenticationConverter(activeSession(admins, customers))));
		return http.build();
	}

	/** A pessoa e lida a cada chamada: sair, trocar a senha ou ser desligado vale na hora. */
	private static Converter<Jwt, AbstractAuthenticationToken> activeSession(AdminRepository admins,
			CustomerRepository customers) {
		return jwt -> {
			UUID id = UUID.fromString(jwt.getSubject());
			Tokens.Role role = Tokens.role(jwt);
			Optional<Integer> version = switch (role) {
				case ADMIN -> admins.findById(id).filter(Admin::isActive).map(Admin::getTokenVersion);
				case CUSTOMER -> customers.findById(id).map(Customer::getTokenVersion);
				case null -> Optional.empty();
			};
			if (version.isEmpty() || version.get() != Tokens.version(jwt)) {
				throw new InvalidBearerTokenException("sessao encerrada");
			}
			return new JwtAuthenticationToken(jwt, AuthorityUtils.createAuthorityList(role.name()));
		};
	}

	private static void problem(jakarta.servlet.http.HttpServletResponse response, HttpStatus status, String code,
			String detail) throws java.io.IOException {
		response.setStatus(status.value());
		response.setContentType("application/problem+json");
		response.setCharacterEncoding("UTF-8");
		response.getWriter().write("{\"status\":%d,\"code\":\"%s\",\"detail\":\"%s\"}"
				.formatted(status.value(), code, detail));
	}

	@Bean
	UrlBasedCorsConfigurationSource corsConfigurationSource(SecurityProperties properties) {
		CorsConfiguration cors = new CorsConfiguration();
		cors.setAllowedOriginPatterns(properties.allowedOrigins());
		cors.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "OPTIONS"));
		cors.setAllowedHeaders(List.of("Authorization", "Content-Type", "Idempotency-Key", "If-None-Match"));
		cors.setExposedHeaders(List.of("ETag"));
		cors.setMaxAge(3600L);
		UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
		source.registerCorsConfiguration("/api/**", cors);
		return source;
	}

	/** Declarado para o Spring nao criar o usuario padrao com senha no log. */
	@Bean
	AuthenticationManager authenticationManager() {
		return authentication -> {
			throw new org.springframework.security.authentication.BadCredentialsException("nao usado");
		};
	}

	@Bean
	PasswordEncoder passwordEncoder() {
		return new BCryptPasswordEncoder(12);
	}

	@Bean
	SecretKey jwtKey(SecurityProperties properties) {
		return new SecretKeySpec(properties.jwtSecret().getBytes(StandardCharsets.UTF_8), "HmacSHA256");
	}

	@Bean
	JwtEncoder jwtEncoder(SecretKey key) {
		return NimbusJwtEncoder.withSecretKey(key).algorithm(MacAlgorithm.HS256).build();
	}

	@Bean
	JwtDecoder jwtDecoder(SecretKey key) {
		NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
		decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(Tokens.ISSUER));
		return decoder;
	}
}
