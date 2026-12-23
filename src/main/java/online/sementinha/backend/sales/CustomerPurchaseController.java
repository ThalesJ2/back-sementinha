package online.sementinha.backend.sales;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

import online.sementinha.backend.shared.ApiException;
import online.sementinha.backend.shared.RateLimiter;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/customer")
@Tag(name = "Cliente · Conta")
public class CustomerPurchaseController {

	private static final Logger LOGGER = LoggerFactory.getLogger(CustomerPurchaseController.class);

	private final CustomerAccess access;
	private final SubscriptionRepository subscriptions;
	private final PaymentRepository payments;
	private final CheckoutService checkout;
	private final SubscriptionCancellation cancellation;
	private final OrderView view;
	private final RateLimiter limiter;

	public CustomerPurchaseController(CustomerAccess access, SubscriptionRepository subscriptions,
			PaymentRepository payments, CheckoutService checkout, SubscriptionCancellation cancellation, OrderView view, RateLimiter limiter) {
		this.access = access;
		this.subscriptions = subscriptions;
		this.payments = payments;
		this.checkout = checkout;
		this.cancellation = cancellation;
		this.view = view;
		this.limiter = limiter;
	}

	public record PaidInstallment(int number, long amountCents, Instant paidAt) {
	}

	public record Renewal(SubscriptionStatus status,
			@Schema(description = "Até quando está pago; é também quando vem a próxima cobrança.", nullable = true) Instant paidUntil,
			long nextAmountCents, @Schema(nullable = true) Instant canceledAt) {
	}

	public record Purchase(OrderView.PublicOrder order,
			@Schema(description = "As mensalidades (ou o pagamento único) que já entraram.") List<PaidInstallment> payments,
			@Schema(description = "Só no Pix Automático.", nullable = true) Renewal renewal) {
	}

	@GetMapping("/purchases")
	@Operation(summary = "As compras da pessoa, com a forma de pagamento e as mensalidades pagas")
	List<Purchase> purchases(@AuthenticationPrincipal Jwt jwt) {
		return owned(jwt).stream().map(this::purchase).toList();
	}

	@GetMapping("/access")
	@Operation(summary = "O que o aplicativo pode liberar", description = "Uma linha por chave liberada. Lista vazia = nada comprado ou tudo vencido.")
	List<Access> access(@AuthenticationPrincipal Jwt jwt) {
		return access.granted(UUID.fromString(jwt.getSubject())).values().stream()
				.sorted(Comparator.comparing(Access::accessKey)).toList();
	}

	@PostMapping("/purchases/claim")
	@Operation(summary = "Traz para a conta uma compra feita com outro e-mail", description = "E-mail da compra mais o CPF ou o código do pedido. Compra que já é de outra conta não muda de dono.")
	List<Purchase> claim(@AuthenticationPrincipal Jwt jwt,
			@Valid @RequestBody CheckoutController.RestoreRequest request, HttpServletRequest http) {
		limiter.acquire("restore-ip", http.getRemoteAddr(), 5);
		limiter.acquire("restore-email", request.email().strip().toLowerCase(), 5);
		checkout.claim(request.email(), request.document(), UUID.fromString(jwt.getSubject()));
		return purchases(jwt);
	}

	@PostMapping("/purchases/{orderId}/cancel")
	@Operation(summary = "Cancela o Pix Automático da própria pessoa", description = "O banco para de cobrar. O acesso vai até o fim do período já pago.")
	Purchase cancel(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID orderId) {
		// Compra de outra pessoa responde igual a compra que nao existe.
		Order order = owned(jwt).stream().filter(found -> found.getId().equals(orderId)).findFirst()
				.orElseThrow(() -> ApiException.notFound("Compra não encontrada."));
		Subscription subscription = subscriptions.findByOrderId(orderId)
				.orElseThrow(() -> ApiException.conflict("SEM_ASSINATURA", "Essa compra não tem cobrança automática."));
		cancellation.cancel(subscriptions.findWithOrderById(subscription.getId()).orElseThrow(), "Cancelada pela pessoa, na conta");
		LOGGER.info("[conta] cliente {} cancelou a assinatura do pedido {}", jwt.getSubject(), order.getCode());
		return purchase(checkout.get(orderId));
	}

	private List<Order> owned(Jwt jwt) {
		return access.orders(UUID.fromString(jwt.getSubject()));
	}

	private Purchase purchase(Order order) {
		List<PaidInstallment> paid = payments.findByOrderIdOrderByInstallmentNumber(order.getId()).stream()
				.map(payment -> new PaidInstallment(payment.getInstallmentNumber(), payment.getAmountCents(),
						payment.getPaidAt())).toList();
		Renewal renewal = subscriptions.findByOrderId(order.getId()).map(subscription -> new Renewal(
				subscription.getStatus(), subscription.getCurrentPeriodEnd(), order.getRenewalCents(),
				subscription.getCanceledAt())).orElse(null);
		return new Purchase(view.of(order), paid, renewal);
	}
}
