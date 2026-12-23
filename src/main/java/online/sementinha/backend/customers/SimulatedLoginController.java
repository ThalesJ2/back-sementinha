package online.sementinha.backend.customers;

import java.util.Locale;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** So existe com WOOVI_SIMULATED=true. A conta de teste e separada: nunca abre a de quem entrou pelo Google. */
@RestController
@ConditionalOnProperty("sementinha.woovi.simulated")
@Tag(name = "Cliente · Conta")
public class SimulatedLoginController {

	private final CustomerService service;

	public SimulatedLoginController(CustomerService service) {
		this.service = service;
	}

	public record SimulatedLoginRequest(@NotBlank @Email @Size(max = 180) String email, @Size(max = 120) String name) {
	}

	@PostMapping("/api/v1/dev/customers/login")
	@Operation(summary = "Finge o login com Google (só no modo simulado)")
	CustomerController.CustomerSession login(@Valid @RequestBody SimulatedLoginRequest request) {
		String email = request.email().strip().toLowerCase(Locale.ROOT);
		return CustomerController.CustomerSession.of(service.login(new GoogleIdentity.Person("simulado:" + email, email,
				false, GoogleIdentity.name(request.name(), email))));
	}
}
