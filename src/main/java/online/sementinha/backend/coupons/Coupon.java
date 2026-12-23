package online.sementinha.backend.coupons;

import java.time.Instant;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;

@Entity
@Table(name = "coupons")
public class Coupon {

	public enum DiscountType {
		PERCENTUAL, VALOR
	}

	/** So faz diferenca no Pix Automatico; no Pix unico ha uma cobranca so. */
	public enum AppliesTo {
		PRIMEIRA_COBRANCA, TODAS_COBRANCAS
	}

	public enum Status {
		ATIVO, INATIVO
	}

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;
	private String code;
	@Enumerated(EnumType.STRING)
	private DiscountType discountType;
	private long discountValue;
	@Enumerated(EnumType.STRING)
	private AppliesTo appliesTo;
	private LocalDate startsOn;
	private LocalDate endsOn;
	private Integer maxUses;
	private boolean oncePerCustomer;
	@Enumerated(EnumType.STRING)
	private Status status;
	@ElementCollection(fetch = FetchType.EAGER)
	@CollectionTable(name = "coupon_products", joinColumns = @JoinColumn(name = "coupon_id"))
	@Column(name = "product_id")
	private Set<UUID> productIds = new HashSet<>();
	private Instant createdAt;
	private Instant updatedAt;

	protected Coupon() {
	}

	Coupon(Instant now) {
		this.createdAt = now;
	}

	void update(CouponController.CouponRequest data, Instant now) {
		this.code = normalize(data.code());
		this.discountType = data.discountType();
		this.discountValue = data.discountValue();
		this.appliesTo = data.appliesTo();
		this.startsOn = data.startsOn();
		this.endsOn = data.endsOn();
		this.maxUses = data.maxUses();
		this.oncePerCustomer = !Boolean.FALSE.equals(data.oncePerCustomer());
		this.status = data.status();
		this.productIds.clear();
		if (data.productIds() != null) {
			this.productIds.addAll(data.productIds());
		}
		this.updatedAt = now;
	}

	/** A pessoa pode digitar "bemvindo10 ". */
	public static String normalize(String code) {
		return code == null || code.isBlank() ? null : code.strip().toUpperCase(Locale.ROOT);
	}

	public boolean isFor(UUID productId) {
		return productIds.isEmpty() || productIds.contains(productId);
	}

	public UUID getId() {
		return id;
	}

	public String getCode() {
		return code;
	}

	public DiscountType getDiscountType() {
		return discountType;
	}

	public long getDiscountValue() {
		return discountValue;
	}

	public AppliesTo getAppliesTo() {
		return appliesTo;
	}

	public LocalDate getStartsOn() {
		return startsOn;
	}

	public LocalDate getEndsOn() {
		return endsOn;
	}

	public Integer getMaxUses() {
		return maxUses;
	}

	public boolean isOncePerCustomer() {
		return oncePerCustomer;
	}

	public Status getStatus() {
		return status;
	}

	public Set<UUID> getProductIds() {
		return productIds;
	}
}
