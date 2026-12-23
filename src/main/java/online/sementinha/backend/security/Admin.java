package online.sementinha.backend.security;

import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "admins")
public class Admin {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;
	private String name;
	private String email;
	private String passwordHash;
	private boolean active = true;
	private int tokenVersion;
	private Instant lastLoginAt;
	private Instant createdAt;

	protected Admin() {
	}

	public Admin(String name, String email, String passwordHash, Instant now) {
		this.name = name.strip();
		this.email = normalize(email);
		this.passwordHash = passwordHash;
		this.createdAt = now;
	}

	public static String normalize(String email) {
		return email.strip().toLowerCase(Locale.ROOT);
	}

	public void loggedIn(Instant now) {
		this.lastLoginAt = now;
	}

	public void revokeTokens() {
		this.tokenVersion++;
	}

	public void changePassword(String passwordHash) {
		this.passwordHash = passwordHash;
		revokeTokens();
	}

	public void changeActive(boolean active) {
		this.active = active;
		revokeTokens();
	}

	public UUID getId() {
		return id;
	}

	public String getName() {
		return name;
	}

	public String getEmail() {
		return email;
	}

	public String getPasswordHash() {
		return passwordHash;
	}

	public boolean isActive() {
		return active;
	}

	public int getTokenVersion() {
		return tokenVersion;
	}

	public Instant getLastLoginAt() {
		return lastLoginAt;
	}
}
