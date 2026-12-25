package online.sementinha.backend.sales;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import io.swagger.v3.oas.annotations.media.Schema;

import online.sementinha.backend.catalog.BillingFrequency;
import online.sementinha.backend.catalog.BillingType;
import online.sementinha.backend.catalog.PaymentMethod;
import online.sementinha.backend.downloads.DownloadLinks;
import online.sementinha.backend.shared.Money;

import org.springframework.stereotype.Component;

/** O pedido como o site pode ver: sem nome, e-mail nem CPF de quem comprou. */
@Component
public class OrderView {

	private final SubscriptionRepository subscriptions;
	private final DownloadLinks downloads;
	private final CheckoutProperties properties;
	private final Clock clock;

	public OrderView(SubscriptionRepository subscriptions, DownloadLinks downloads, CheckoutProperties properties,
			Clock clock) {
		this.subscriptions = subscriptions;
		this.downloads = downloads;
		this.properties = properties;
		this.clock = clock;
	}

	public record PublicOrder(
			@Schema(description = "Guarde no aparelho: é com ele que se consulta o pedido.") UUID id,
			@Schema(description = "Código curto, para o atendimento e para recuperar a compra.", example = "SEM-7K3M9Q2X") String code,
			OrderStatus status,
			String productSlug,
			String productName,
			BillingType billingType,
			@Schema(nullable = true) BillingFrequency frequency,
			@Schema(description = "PIX = uma vez só. PIX_AUTOMATICO = o banco cobra a cada período.") PaymentMethod paymentMethod,
			@Schema(description = "Preço cheio, sem o cupom.") long listPriceCents,
			@Schema(nullable = true) String couponCode,
			long discountCents,
			@Schema(description = "O que se paga agora.") long amountCents,
			@Schema(example = "R$ 19,90") String amount,
			@Schema(description = "As próximas cobranças do Pix Automático.", nullable = true) Long renewalCents,
			@Schema(description = "Só enquanto está PENDENTE.", nullable = true) Pix pix,
			@Schema(nullable = true) Instant paidAt,
			Access access,
			@Schema(description = "Só com a compra paga e se o produto tiver ZIP. O link muda a cada consulta.", nullable = true) DownloadLinks.Download download) {
	}

	public record Pix(
			@Schema(description = "Pix copia e cola.") String copyPaste,
			@Schema(description = "Imagem do QR Code, neste servidor.", example = "/api/v1/public/orders/{id}/qrcode.svg") String qrCodePath,
			@Schema(description = "Página de pagamento da Woovi, se houver.", nullable = true) String paymentLinkUrl,
			Instant expiresAt) {
	}

	public PublicOrder of(Order order) {
		Pix pix = order.getStatus() != OrderStatus.PENDENTE || order.getBrCode() == null ? null
				: new Pix(order.getBrCode(), "/api/v1/public/orders/" + order.getId() + "/qrcode.svg",
						order.getPaymentLinkUrl(), order.getExpiresAt());
		Access access = access(order);
		return new PublicOrder(order.getId(), order.getCode(), order.getStatus(), order.getProductSlug(),
				order.getProductName(), order.getBillingType(), order.getFrequency(),
				order.getPaymentMethod(), order.getListPriceCents(), order.getCouponCode(), order.getDiscountCents(),
				order.getAmountCents(), Money.format(order.getAmountCents()), order.getRenewalCents(), pix, order.getPaidAt(),
				access, download(order, access));
	}

	DownloadLinks.Download download(Order order, Access access) {
		return access.granted() ? downloads.create(order.getId(), order.getProductId()).orElse(null) : null;
	}

	public Access access(Order order) {
		Subscription subscription = order.isSubscription()
				? subscriptions.findByOrderId(order.getId()).orElse(null) : null;
		return Access.of(order, subscription, properties.gracePeriod(), clock.instant());
	}
}
