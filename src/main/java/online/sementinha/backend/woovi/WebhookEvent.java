package online.sementinha.backend.woovi;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Cada aviso da Woovi e o que foi feito com ele. O corpo fica guardado sem os dados da pessoa. */
@Entity
@Table(name = "webhook_events")
public class WebhookEvent {

	public enum Outcome {
		PROCESSADO,
		/** Nao e de um pedido nosso ou nao muda nada. */
		IGNORADO,
		/** Recusado de proposito, como um valor menor que o do pedido. Merece ser olhado. */
		REJEITADO,
		/** Deu erro; a Woovi envia de novo. */
		FALHOU
	}

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;
	private String idempotencyKey;
	private String event;
	private String correlationId;
	@Enumerated(EnumType.STRING)
	private Outcome outcome;
	private String reason;
	private String payload;
	private Instant receivedAt;

	protected WebhookEvent() {
	}

	WebhookEvent(String idempotencyKey, String event, String correlationId, String payload, Instant now) {
		this.idempotencyKey = idempotencyKey;
		this.event = event;
		this.correlationId = correlationId;
		this.payload = payload;
		this.receivedAt = now;
	}

	void resolve(Outcome outcome, String reason) {
		this.outcome = outcome;
		this.reason = reason;
	}

	boolean isSettled() {
		return outcome == Outcome.PROCESSADO || outcome == Outcome.REJEITADO;
	}

	public UUID getId() {
		return id;
	}

	public String getEvent() {
		return event;
	}

	public String getCorrelationId() {
		return correlationId;
	}

	public Outcome getOutcome() {
		return outcome;
	}

	public String getReason() {
		return reason;
	}

	public Instant getReceivedAt() {
		return receivedAt;
	}
}
