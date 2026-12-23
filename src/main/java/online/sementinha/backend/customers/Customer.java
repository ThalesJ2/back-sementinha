package online.sementinha.backend.customers;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** O adulto que entrou com o Google. */
@Entity
@Table(name = "customers")
public class Customer {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;
	private String googleSub;
	private String email;
	private boolean emailTrusted;
	private String name;
	private int tokenVersion;
	private Instant lastLoginAt;
	private Instant createdAt;

	protected Customer() {
	}

	Customer(String googleSub, Instant now) {
		this.googleSub = googleSub;
		this.createdAt = now;
	}

	void loggedIn(GoogleIdentity.Person person, Instant now) {
		this.email = person.email();
		this.emailTrusted = person.emailTrusted();
		this.name = person.name();
		this.lastLoginAt = now;
	}

	void revokeTokens() {
		this.tokenVersion++;
	}

	public UUID getId() {
		return id;
	}

	public String getEmail() {
		return email;
	}

	/** O e-mail que prova ser dono das compras feitas sem login; null quando o Google nao garante. */
	public String provenEmail() {
		return emailTrusted ? email : null;
	}

	public String getName() {
		return name;
	}

	public int getTokenVersion() {
		return tokenVersion;
	}
}
