package online.sementinha.backend.catalog;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "products")
public class Product {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;
	private String slug;
	private String name;
	private String description;
	@Enumerated(EnumType.STRING)
	private BillingType billingType;
	@Enumerated(EnumType.STRING)
	private BillingFrequency frequency;
	private long priceCents;
	private Long compareAtCents;
	private String accessKey;
	private String imageUrl;
	@Enumerated(EnumType.STRING)
	private ProductStatus status;
	private boolean acceptsSinglePix;
	private int sortOrder;
	private Instant createdAt;
	private Instant updatedAt;

	protected Product() {
	}

	public Product(Instant now) {
		this.createdAt = now;
	}

	/** Produto de pagamento unico que libera so uma coisa, com o endereco igual a chave. Nasce escondido. */
	public static Product single(String key, String name, String description, long priceCents, int sortOrder, Instant now) {
		Product product = new Product(now);
		product.slug = key;
		product.accessKey = key;
		product.name = name;
		product.description = description;
		product.billingType = BillingType.AVULSO;
		product.priceCents = priceCents;
		product.status = ProductStatus.INATIVO;
		product.sortOrder = sortOrder;
		product.updatedAt = now;
		return product;
	}

	public void hide(Instant now) {
		if (status != ProductStatus.INATIVO) {
			this.status = ProductStatus.INATIVO;
			this.updatedAt = now;
		}
	}

	void update(ProductController.ProductRequest data, Instant now) {
		this.slug = data.slug();
		this.name = data.name().strip();
		this.description = data.description();
		this.billingType = data.billingType();
		this.frequency = data.frequency();
		this.priceCents = data.priceCents();
		this.compareAtCents = data.compareAtCents();
		this.accessKey = data.accessKey();
		this.imageUrl = data.imageUrl();
		this.status = data.status();
		this.acceptsSinglePix = data.billingType() == BillingType.ASSINATURA && Boolean.TRUE.equals(data.acceptsSinglePix());
		this.sortOrder = data.sortOrder() == null ? 0 : data.sortOrder();
		this.updatedAt = now;
	}

	public UUID getId() {
		return id;
	}

	public String getSlug() {
		return slug;
	}

	public String getName() {
		return name;
	}

	public String getDescription() {
		return description;
	}

	public BillingType getBillingType() {
		return billingType;
	}

	public BillingFrequency getFrequency() {
		return frequency;
	}

	public long getPriceCents() {
		return priceCents;
	}

	public Long getCompareAtCents() {
		return compareAtCents;
	}

	public String getAccessKey() {
		return accessKey;
	}

	public String getImageUrl() {
		return imageUrl;
	}

	public ProductStatus getStatus() {
		return status;
	}

	public boolean isAcceptsSinglePix() {
		return acceptsSinglePix;
	}

	/** As formas de pagar; a primeira e a padrao. */
	public List<PaymentMethod> getPaymentMethods() {
		if (billingType == BillingType.AVULSO) {
			return List.of(PaymentMethod.PIX);
		}
		return acceptsSinglePix ? List.of(PaymentMethod.PIX_AUTOMATICO, PaymentMethod.PIX)
				: List.of(PaymentMethod.PIX_AUTOMATICO);
	}

	public int getSortOrder() {
		return sortOrder;
	}

	public Instant getUpdatedAt() {
		return updatedAt;
	}
}
