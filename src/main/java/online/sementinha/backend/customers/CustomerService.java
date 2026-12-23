package online.sementinha.backend.customers;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import online.sementinha.backend.security.SecurityProperties;
import online.sementinha.backend.security.Tokens;
import online.sementinha.backend.shared.ApiException;
import online.sementinha.backend.shared.DatabaseLock;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CustomerService {

	private final CustomerRepository repository;
	private final Tokens tokens;
	private final SecurityProperties properties;
	private final DatabaseLock lock;
	private final Clock clock;

	public CustomerService(CustomerRepository repository, Tokens tokens, SecurityProperties properties,
			DatabaseLock lock, Clock clock) {
		this.repository = repository;
		this.tokens = tokens;
		this.properties = properties;
		this.lock = lock;
		this.clock = clock;
	}

	public record Session(String token, long expiresInSeconds, Customer customer) {
	}

	/** No primeiro acesso cria a conta; nos outros atualiza o nome e o e-mail. */
	@Transactional
	public Session login(GoogleIdentity.Person person) {
		lock.acquire("cliente:" + person.sub());
		Instant now = clock.instant();
		Customer customer = repository.findByGoogleSub(person.sub()).orElseGet(() -> new Customer(person.sub(), now));
		customer.loggedIn(person, now);
		repository.save(customer);
		String token = tokens.issue(Tokens.Role.CUSTOMER, customer.getId(), customer.getTokenVersion(),
				properties.customerTokenTtl());
		return new Session(token, properties.customerTokenTtl().toSeconds(), customer);
	}

	@Transactional
	public void logout(UUID id) {
		get(id).revokeTokens();
	}

	public Customer get(UUID id) {
		return repository.findById(id).orElseThrow(() -> ApiException.notFound("Conta não encontrada."));
	}
}
