package online.sementinha.backend.security;

import java.util.List;
import java.util.UUID;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/admins")
@Tag(name = "Painel · Admins")
public class AdminController {

	private final AdminService service;

	public AdminController(AdminService service) {
		this.service = service;
	}

	public record NewAdminRequest(@NotBlank @Size(max = 120) String name, @NotBlank @Email @Size(max = 180) String email,
			@NotBlank String password) {
	}

	public record ActiveRequest(@NotNull Boolean active) {
	}

	@GetMapping
	@Operation(summary = "Lista os admins")
	List<AdminResponse> list() {
		return service.list().stream().map(AdminResponse::of).toList();
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(summary = "Cria um admin", description = "Senha de 10 a 72 caracteres.")
	AdminResponse create(@Valid @RequestBody NewAdminRequest request) {
		return AdminResponse.of(service.create(request.name(), request.email(), request.password()));
	}

	@PatchMapping("/{id}")
	@Operation(summary = "Liga ou desliga um admin", description = "Desligar derruba as sessões dele na hora.")
	AdminResponse active(@PathVariable UUID id, @Valid @RequestBody ActiveRequest request) {
		return AdminResponse.of(service.changeActive(id, request.active()));
	}
}
