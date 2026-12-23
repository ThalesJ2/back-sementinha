package online.sementinha.backend.sales;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;

/** O Pix Automatico de um pedido. */
@Entity
@Table(name = "subscriptions")
public class Subscription {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;
	@OneToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "order_id")
	private Order order;
	@Enumerated(EnumType.STRING)
	private SubscriptionStatus status;
	private String wooviId;
	private Instant approvedAt;
	private Instant currentPeriodEnd;
	private Instant canceledAt;
	private String cancelReason;
	/** false = o cupom era so da primeira cobranca e a Woovi ainda nao voltou ao preco cheio. */
	private boolean valueSynced;
	private Instant lastCheckedAt;
	private Instant createdAt;
	private Instant updatedAt;

	protected Subscription() {
	}

	Subscription(Order order, Instant now) {
		this.order = order;
		this.status = SubscriptionStatus.AGUARDANDO_APROVACAO;
		this.valueSynced = order.getRenewalCents() == order.getAmountCents();
		this.createdAt = now;
		this.updatedAt = now;
	}

	void linkWoovi(String wooviId, Instant now) {
		this.wooviId = wooviId;
		this.updatedAt = now;
	}

	void approve(Instant now) {
		if (approvedAt == null) {
			this.approvedAt = now;
			this.updatedAt = now;
		}
	}

	/**
	 * Mais um periodo pago. Conta do fim do periodo atual (quem paga adiantado
	 * nao perde dias) ou do pagamento, quando ele veio depois do vencimento.
	 */
	void periodPaid(Instant paidAt, Instant now) {
		approve(now);
		Instant start = currentPeriodEnd == null || currentPeriodEnd.isBefore(paidAt) ? paidAt : currentPeriodEnd;
		this.currentPeriodEnd = order.getFrequency().after(start);
		if (status != SubscriptionStatus.CANCELADA) {
			this.status = SubscriptionStatus.ATIVA;
		}
		this.updatedAt = now;
	}

	void overdue(Instant now) {
		if (status == SubscriptionStatus.ATIVA) {
			this.status = SubscriptionStatus.INADIMPLENTE;
			this.updatedAt = now;
		}
	}

	void cancel(String reason, Instant now) {
		if (status != SubscriptionStatus.CANCELADA) {
			this.status = SubscriptionStatus.CANCELADA;
			this.canceledAt = now;
			this.cancelReason = reason;
			this.updatedAt = now;
		}
	}

	void valueSynced(Instant now) {
		this.valueSynced = true;
		this.updatedAt = now;
	}

	void checked(Instant now) {
		this.lastCheckedAt = now;
	}

	public UUID getId() {
		return id;
	}

	public Order getOrder() {
		return order;
	}

	public SubscriptionStatus getStatus() {
		return status;
	}

	public String getWooviId() {
		return wooviId;
	}

	public Instant getApprovedAt() {
		return approvedAt;
	}

	public Instant getCurrentPeriodEnd() {
		return currentPeriodEnd;
	}

	public Instant getCanceledAt() {
		return canceledAt;
	}

	public String getCancelReason() {
		return cancelReason;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}
}
