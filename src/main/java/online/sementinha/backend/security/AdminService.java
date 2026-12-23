package online.sementinha.backend.security;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import online.sementinha.backend.shared.ApiException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminService {

	private static final Logger LOGGER = LoggerFactory.getLogger(AdminService.class);

	private final AdminRepository repository;
	private final PasswordEncoder encoder;
	private final Tokens tokens;
	private final SecurityProperties properties;
	private final Clock clock;
	/** Comparado quando o e-mail nao existe, para a resposta demorar o mesmo tanto. */
	private final String unusedHash;

	public AdminService(AdminRepository repository, PasswordEncoder encoder, Tokens tokens,
			SecurityProperties properties, Clock clock) {
		this.repository = repository;
		this.encoder = encoder;
		this.tokens = tokens;
		this.properties = properties;
		this.clock = clock;
		this.unusedHash = encoder.encode(UUID.randomUUID().toString());
	}

	public record Session(String token, long expiresInSeconds, Admin admin) {
	}

	@Transactional
	public Session login(String email, String password) {
		Admin admin = repository.findByEmail(Admin.normalize(email)).orElse(null);
		boolean matches = encoder.matches(password, admin == null ? unusedHash : admin.getPasswordHash());
		if (admin == null || !matches || !admin.isActive()) {
			throw new ApiException(HttpStatus.UNAUTHORIZED, "LOGIN_INVALIDO", "E-mail ou senha incorretos.");
		}
		Instant now = clock.instant();
		admin.loggedIn(now);
		String token = tokens.issue(Tokens.Role.ADMIN, admin.getId(), admin.getTokenVersion(), properties.tokenTtl());
		return new Session(token, properties.tokenTtl().toSeconds(), admin);
	}

	@Transactional
	public void logout(UUID adminId) {
		get(adminId).revokeTokens();
	}

	@Transactional
	public void changePassword(UUID adminId, String current, String next) {
		Admin admin = get(adminId);
		if (!encoder.matches(current, admin.getPasswordHash())) {
			throw ApiException.invalid("A senha atual não confere.");
		}
		admin.changePassword(hash(next));
	}

	@Transactional(readOnly = true)
	public List<Admin> list() {
		return repository.findAll();
	}

	@Transactional
	public Admin create(String name, String email, String password) {
		if (repository.existsByEmail(Admin.normalize(email))) {
			throw ApiException.conflict("EMAIL_EM_USO", "Já existe um admin com esse e-mail.");
		}
		return repository.save(new Admin(name, email, hash(password), clock.instant()));
	}

	@Transactional
	public Admin changeActive(UUID id, boolean active) {
		List<Admin> activeAdmins = repository.lockActive();
		Admin admin = get(id);
		if (!active && activeAdmins.size() == 1 && activeAdmins.getFirst().getId().equals(id)) {
			throw ApiException.conflict("ULTIMO_ADMIN", "Este é o único admin ativo.");
		}
		admin.changeActive(active);
		return admin;
	}

	public Admin get(UUID id) {
		return repository.findById(id).orElseThrow(() -> ApiException.notFound("Admin não encontrado."));
	}

	/** O BCrypt so le 72 bytes: acima disso o fim da senha seria ignorado calado. */
	private String hash(String password) {
		if (password.length() < 10 || password.getBytes(StandardCharsets.UTF_8).length > 72) {
			throw ApiException.invalid("A senha precisa ter de 10 a 72 caracteres.");
		}
		return encoder.encode(password);
	}

	@EventListener(ApplicationReadyEvent.class)
	void createFirstAdmin() {
		if (repository.count() > 0) {
			return;
		}
		SecurityProperties.FirstAdmin first = properties.firstAdmin();
		if (first == null || first.email() == null || first.email().isBlank() || first.password() == null) {
			LOGGER.warn("Nenhum admin cadastrado: defina ADMIN_EMAIL e ADMIN_PASSWORD e reinicie para criar o primeiro");
			return;
		}
		repository.save(new Admin(first.name(), first.email(), hash(first.password()), clock.instant()));
		LOGGER.info("Primeiro admin criado");
	}
}
