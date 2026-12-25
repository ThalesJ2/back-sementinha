package online.sementinha.backend.sales;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import online.sementinha.backend.catalog.BillingFrequency;
import online.sementinha.backend.catalog.BillingType;
import online.sementinha.backend.catalog.PaymentMethod;
import online.sementinha.backend.catalog.Product;
import online.sementinha.backend.coupons.Price;
import online.sementinha.backend.tracking.Attribution;
import online.sementinha.backend.tracking.Channel;

/** Uma compra. O id tambem e o correlationID enviado a Woovi. */
@Entity
@Table(name = "orders")
public class Order {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;
	private String code;
	private UUID productId;
	private String productSlug;
	private String productName;
	@Enumerated(EnumType.STRING)
	private BillingType billingType;
	@Enumerated(EnumType.STRING)
	private BillingFrequency frequency;
	@Enumerated(EnumType.STRING)
	private PaymentMethod paymentMethod;
	private String accessKey;
	/** Preco cheio, sem o cupom. */
	private long listPriceCents;
	private long discountCents;
	/** O que se paga agora; no Pix Automatico, a primeira cobranca. */
	private long amountCents;
	/** As proximas cobrancas do Pix Automatico; null quando nao renova. */
	private Long renewalCents;
	private UUID couponId;
	private String couponCode;
	/** A conta Google de quem comprou logado. */
	private UUID customerId;
	/** Fim do periodo do plano pago num Pix so. */
	private Instant accessUntil;
	@Enumerated(EnumType.STRING)
	private OrderStatus status;
	private String buyerName;
	private String buyerEmail;
	private String buyerCpf;
	private String buyerPhone;
	private String wooviId;
	private String brCode;
	private String paymentLinkUrl;
	private Instant expiresAt;
	private Instant paidAt;
	private String failureReason;
	private Instant lastCheckedAt;
	private String idempotencyKey;
	private UUID visitorId;
	private String utmSource;
	private String utmMedium;
	private String utmCampaign;
	private String utmContent;
	private String utmTerm;
	@Enumerated(EnumType.STRING)
	private Channel channel;
	private Instant createdAt;
	private Instant updatedAt;

	protected Order() {
	}

	Order(String code, Product product, PaymentMethod paymentMethod, Price price, Buyer buyer, UUID customerId, String idempotencyKey,
			UUID visitorId, Attribution attribution, Instant expiresAt, Instant now) {
		this.code = code;
		this.productId = product.getId();
		this.productSlug = product.getSlug();
		this.productName = product.getName();
		this.billingType = product.getBillingType();
		this.frequency = product.getFrequency();
		this.accessKey = product.getAccessKey();
		this.paymentMethod = paymentMethod;
		this.listPriceCents = price.listCents();
		this.discountCents = price.discountCents();
		this.amountCents = price.amountCents();
		this.renewalCents = price.renewalCents();
		if (price.coupon() != null) {
			this.couponId = price.coupon().getId();
			this.couponCode = price.coupon().getCode();
		}
		this.customerId = customerId;
		this.status = OrderStatus.PENDENTE;
		this.buyerName = buyer.name();
		this.buyerEmail = buyer.email();
		this.buyerCpf = buyer.cpf();
		this.buyerPhone = buyer.phone();
		this.idempotencyKey = idempotencyKey;
		this.visitorId = visitorId;
		this.utmSource = attribution.source();
		this.utmMedium = attribution.medium();
		this.utmCampaign = attribution.campaign();
		this.utmContent = attribution.content();
		this.utmTerm = attribution.term();
		this.channel = attribution.channel();
		this.expiresAt = expiresAt;
		this.createdAt = now;
		this.updatedAt = now;
	}

	/** Dados ja limpos e conferidos. */
	public record Buyer(String name, String email, String cpf, String phone) {
	}

	void chargeCreated(String wooviId, String brCode, String paymentLinkUrl, Instant now) {
		this.wooviId = wooviId;
		this.brCode = brCode;
		this.paymentLinkUrl = paymentLinkUrl;
		this.updatedAt = now;
	}

	/** Vale tambem para pedido expirado: se o dinheiro entrou, a compra foi feita. */
	void pay(Instant paidAt, Instant now) {
		this.status = OrderStatus.PAGO;
		this.paidAt = paidAt;
		this.failureReason = null;
		this.updatedAt = now;
	}

	/** @param start quando o periodo comeca: agora ou no fim do periodo que a pessoa ja tinha */
	void grantPeriod(Instant start) {
		this.accessUntil = frequency.after(start);
	}

	void assign(UUID customerId) {
		this.customerId = customerId;
	}

	void close(OrderStatus status, String reason, Instant now) {
		this.status = status;
		this.failureReason = reason;
		this.updatedAt = now;
	}

	void checked(Instant now) {
		this.lastCheckedAt = now;
	}

	/** Cobra sozinho a cada periodo. O plano pago num Pix so nao e assinatura. */
	public boolean isSubscription() {
		return paymentMethod == PaymentMethod.PIX_AUTOMATICO;
	}

	public boolean isPrepaidPlan() {
		return billingType == BillingType.ASSINATURA && !isSubscription();
	}

	public UUID getId() {
		return id;
	}

	public String getCode() {
		return code;
	}

	public UUID getProductId() {
		return productId;
	}

	public String getProductSlug() {
		return productSlug;
	}

	public String getProductName() {
		return productName;
	}

	public BillingType getBillingType() {
		return billingType;
	}

	public BillingFrequency getFrequency() {
		return frequency;
	}

	public PaymentMethod getPaymentMethod() {
		return paymentMethod;
	}

	public String getAccessKey() {
		return accessKey;
	}

	public long getAmountCents() {
		return amountCents;
	}

	public long getListPriceCents() {
		return listPriceCents;
	}

	public long getDiscountCents() {
		return discountCents;
	}

	public Long getRenewalCents() {
		return renewalCents;
	}

	public String getCouponCode() {
		return couponCode;
	}

	public UUID getCustomerId() {
		return customerId;
	}

	public Instant getAccessUntil() {
		return accessUntil;
	}

	public OrderStatus getStatus() {
		return status;
	}

	public String getBuyerName() {
		return buyerName;
	}

	public String getBuyerEmail() {
		return buyerEmail;
	}

	public String getBuyerCpf() {
		return buyerCpf;
	}

	public String getBuyerPhone() {
		return buyerPhone;
	}

	public String getWooviId() {
		return wooviId;
	}

	public String getBrCode() {
		return brCode;
	}

	public String getPaymentLinkUrl() {
		return paymentLinkUrl;
	}

	public Instant getExpiresAt() {
		return expiresAt;
	}

	public Instant getPaidAt() {
		return paidAt;
	}

	public String getFailureReason() {
		return failureReason;
	}

	public String getUtmSource() {
		return utmSource;
	}

	public String getUtmMedium() {
		return utmMedium;
	}

	public String getUtmCampaign() {
		return utmCampaign;
	}

	public String getUtmContent() {
		return utmContent;
	}

	public String getUtmTerm() {
		return utmTerm;
	}

	public Channel getChannel() {
		return channel;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}
}
