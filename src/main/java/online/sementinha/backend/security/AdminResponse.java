package online.sementinha.backend.security;

import java.time.Instant;
import java.util.UUID;

public record AdminResponse(UUID id, String name, String email, boolean active, Instant lastLoginAt) {

	static AdminResponse of(Admin admin) {
		return new AdminResponse(admin.getId(), admin.getName(), admin.getEmail(), admin.isActive(),
				admin.getLastLoginAt());
	}
}
