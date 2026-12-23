package online.sementinha.backend.sales;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Dinheiro que entrou. Nunca muda depois de gravado. */
@Entity
@Table(name = "payments")
public class Payment {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;
	private UUID orderId;
	private int installmentNumber;
	private long amountCents;
	private String wooviId;
	private Instant paidAt;
	private Instant createdAt;

	protected Payment() {
	}

	Payment(UUID orderId, int installmentNumber, long amountCents, String wooviId, Instant paidAt, Instant now) {
		this.orderId = orderId;
		this.installmentNumber = installmentNumber;
		this.amountCents = amountCents;
		this.wooviId = wooviId;
		this.paidAt = paidAt;
		this.createdAt = now;
	}

	public int getInstallmentNumber() {
		return installmentNumber;
	}

	public long getAmountCents() {
		return amountCents;
	}

	public Instant getPaidAt() {
		return paidAt;
	}
}
