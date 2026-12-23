package online.sementinha.backend.security;

import java.util.UUID;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import online.sementinha.backend.shared.RateLimiter;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "Painel · Acesso")
public class AuthController {

	private final AdminService service;
	private final RateLimiter limiter;

	public AuthController(AdminService service, RateLimiter limiter) {
		this.service = service;
		this.limiter = limiter;
	}

	public record LoginRequest(
			@Schema(example = "admin@exemplo.com") @NotBlank @Size(max = 180) String email,
			@NotBlank @Size(max = 200) String password) {
	}

	public record LoginResponse(String accessToken, long expiresInSeconds, AdminResponse admin) {
	}

	public record PasswordRequest(@NotBlank String currentPassword, @NotBlank String newPassword) {
	}

	@PostMapping("/login")
	@Operation(summary = "Entra no painel", description = "Até 10 tentativas por minuto por IP e 5 por e-mail.")
	LoginResponse login(@Valid @RequestBody LoginRequest request, HttpServletRequest http) {
		limiter.acquire("login-ip", http.getRemoteAddr(), 10);
		limiter.acquire("login-email", Admin.normalize(request.email()), 5);
		AdminService.Session session = service.login(request.email(), request.password());
		return new LoginResponse(session.token(), session.expiresInSeconds(), AdminResponse.of(session.admin()));
	}

	@PostMapping("/logout")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(summary = "Sai do painel em todos os aparelhos")
	void logout(@AuthenticationPrincipal Jwt jwt) {
		service.logout(UUID.fromString(jwt.getSubject()));
	}

	@GetMapping("/me")
	@Operation(summary = "Quem está logado")
	AdminResponse me(@AuthenticationPrincipal Jwt jwt) {
		return AdminResponse.of(service.get(UUID.fromString(jwt.getSubject())));
	}

	@PostMapping("/password")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(summary = "Troca a própria senha", description = "Derruba todas as sessões, inclusive a atual.")
	void password(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody PasswordRequest request) {
		service.changePassword(UUID.fromString(jwt.getSubject()), request.currentPassword(), request.newPassword());
	}
}
