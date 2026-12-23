package online.sementinha.backend.shared;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Limite por minuto, na memoria desta instancia. A chave (acao + IP) some em
 * um minuto e nunca vai para o banco.
 */
@Component
public class RateLimiter {

	private final Cache<String, AtomicInteger> hits = Caffeine.newBuilder()
			.expireAfterWrite(Duration.ofMinutes(1))
			.maximumSize(100_000)
			.build();

	public boolean tryAcquire(String action, String client, int perMinute) {
		return hits.get(action + '|' + client, key -> new AtomicInteger()).incrementAndGet() <= perMinute;
	}

	public void acquire(String action, String client, int perMinute) {
		if (!tryAcquire(action, client, perMinute)) {
			throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "MUITAS_TENTATIVAS",
					"Muitas tentativas seguidas. Espere um minuto e tente de novo.");
		}
	}
}
