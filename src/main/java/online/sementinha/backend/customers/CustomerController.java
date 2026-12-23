package online.sementinha.backend.customers;

import java.util.UUID;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import online.sementinha.backend.shared.RateLimiter;
import online.sementinha.backend.woovi.WooviProperties;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "Cliente · Conta")
public class CustomerController {

	private final CustomerService service;
	private final GoogleIdentity google;
	private final GoogleProperties properties;
	private final WooviProperties woovi;
	private final RateLimiter limiter;

	public CustomerController(CustomerService service, GoogleIdentity google, GoogleProperties properties,
			WooviProperties woovi, RateLimiter limiter) {
		this.service = service;
		this.google = google;
		this.properties = properties;
		this.woovi = woovi;
		this.limiter = limiter;
	}

	public record LoginConfig(
			@Schema(description = "Use no botão do Google; null = login desligado.", nullable = true) String googleClientId,
			@Schema(description = "true = existe o login de teste, sem Google.") boolean simulated) {
	}

	public record GoogleLoginRequest(
			@Schema(description = "O `credential` que o botão do Google entrega.") @NotBlank @Size(max = 8000) String credential) {
	}

	public record CustomerResponse(UUID id, String name, String email) {

		static CustomerResponse of(Customer customer) {
			return new CustomerResponse(customer.getId(), customer.getName(), customer.getEmail());
		}
	}

	public record CustomerSession(String accessToken, long expiresInSeconds, CustomerResponse customer) {

		static CustomerSession of(CustomerService.Session session) {
			return new CustomerSession(session.token(), session.expiresInSeconds(),
					CustomerResponse.of(session.customer()));
		}
	}

	@GetMapping("/api/v1/public/login-config")
	@Operation(summary = "O que o site precisa para mostrar o botão do Google")
	LoginConfig config() {
		return new LoginConfig(properties.clientIds().isEmpty() ? null : properties.clientIds().getFirst(),
				woovi.simulated());
	}

	@PostMapping("/api/v1/customer/auth/google")
	@Operation(summary = "Entra com o Google", description = "Cria a conta no primeiro acesso. O token vale 30 dias. Só para o adulto: a criança não faz login.")
	CustomerSession google(@Valid @RequestBody GoogleLoginRequest request, HttpServletRequest http) {
		limiter.acquire("google-login", http.getRemoteAddr(), 10);
		return CustomerSession.of(service.login(google.verify(request.credential())));
	}

	@PostMapping("/api/v1/customer/auth/logout")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(summary = "Sai da conta em todos os aparelhos")
	void logout(@AuthenticationPrincipal Jwt jwt) {
		service.logout(UUID.fromString(jwt.getSubject()));
	}

	@GetMapping("/api/v1/customer/me")
	@Operation(summary = "Quem está logado")
	CustomerResponse me(@AuthenticationPrincipal Jwt jwt) {
		return CustomerResponse.of(service.get(UUID.fromString(jwt.getSubject())));
	}
}
