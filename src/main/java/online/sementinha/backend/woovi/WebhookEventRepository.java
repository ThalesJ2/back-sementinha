package online.sementinha.backend.woovi;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface WebhookEventRepository extends JpaRepository<WebhookEvent, UUID> {

	Optional<WebhookEvent> findByIdempotencyKey(String key);

	Optional<WebhookEvent> findFirstByOrderByReceivedAtDesc();
}
