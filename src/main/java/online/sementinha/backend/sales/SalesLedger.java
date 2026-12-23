package online.sementinha.backend.sales;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import online.sementinha.backend.shared.ApiException;
import online.sementinha.backend.shared.DatabaseLock;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * O unico lugar que muda a situacao de um pedido. O webhook, a conferencia
 * automatica e o painel chamam os mesmos metodos, todos com o pedido travado,
 * entao o mesmo pagamento avisado duas vezes entra uma vez so.
 */
@Service
public class SalesLedger {

	private static final Logger LOGGER = LoggerFactory.getLogger(SalesLedger.class);

	public enum Result {
		APLICADO, REPETIDO, RECUSADO
	}

	private final OrderRepository orders;
	private final SubscriptionRepository subscriptions;
	private final PaymentRepository payments;
	private final DatabaseLock advisoryLock;
	private final Clock clock;

	public SalesLedger(OrderRepository orders, SubscriptionRepository subscriptions, PaymentRepository payments,
			DatabaseLock advisoryLock, Clock clock) {
		this.orders = orders;
		this.subscriptions = subscriptions;
		this.payments = payments;
		this.advisoryLock = advisoryLock;
		this.clock = clock;
	}

	@Transactional
	public void chargeCreated(UUID orderId, String wooviId, String brCode, String paymentLinkUrl) {
		Order order = lock(orderId);
		Instant now = clock.instant();
		order.chargeCreated(wooviId, brCode, paymentLinkUrl, now);
		subscriptions.findByOrderId(orderId).ifPresent(subscription -> subscription.linkWoovi(wooviId, now));
	}

	/**
	 * Um pagamento confirmado pela Woovi.
	 *
	 * @param installment parcela da assinatura; null no avulso ou quando a Woovi nao informou
	 * @param paidAt      null = agora
	 */
	@Transactional
	public Result paid(UUID orderId, Integer installment, long amountCents, String wooviId, Instant paidAt) {
		Order order = lock(orderId);
		Instant now = clock.instant();
		Instant when = paidAt == null || paidAt.isAfter(now) ? now : paidAt;
		int number = installment == null ? 1 : installment;
		if (number < 1 || !order.isSubscription() && number != 1) {
			return Result.RECUSADO;
		}
		if (payments.existsByOrderIdAndInstallmentNumber(orderId, number)) {
			return Result.REPETIDO;
		}
		// Nunca libera por menos do que o combinado.
		if (amountCents < order.getAmountCents()) {
			LOGGER.error("[vendas] pedido {}: pago {} centavos, o valor e {} - NAO aplicado", order.getCode(),
					amountCents, order.getAmountCents());
			return Result.RECUSADO;
		}
		payments.save(new Payment(orderId, number, amountCents, wooviId, when, now));
		if (order.getStatus() != OrderStatus.PAGO) {
			order.pay(when, now);
			if (order.isPrepaidPlan()) {
				grantPeriod(order, when);
			}
		}
		subscriptions.findByOrderId(orderId).ifPresent(subscription -> subscription.periodPaid(when, now));
		LOGGER.info("[vendas] pedido {} pago: parcela {}, {} centavos", order.getCode(), number, amountCents);
		return Result.APLICADO;
	}

	/** Quem renova antes do fim nao perde os dias que faltavam. */
	private void grantPeriod(Order order, Instant paidAt) {
		advisoryLock.acquire("acesso:" + order.getBuyerEmail() + "|" + order.getAccessKey());
		order.grantPeriod(orders.findLastAccessUntil(order.getBuyerEmail(), order.getAccessKey())
				.filter(end -> end.isAfter(paidAt)).orElse(paidAt));
	}

	/** So fecha pedido pendente: um aviso atrasado nao desfaz uma venda. */
	@Transactional
	public Result close(UUID orderId, OrderStatus status, String reason) {
		Order order = lock(orderId);
		if (order.getStatus() != OrderStatus.PENDENTE) {
			return Result.REPETIDO;
		}
		order.close(status, reason, clock.instant());
		LOGGER.info("[vendas] pedido {} -> {}", order.getCode(), status);
		return Result.APLICADO;
	}

	@Transactional
	public Result approved(UUID orderId) {
		lock(orderId);
		subscription(orderId).approve(clock.instant());
		return Result.APLICADO;
	}

	@Transactional
	public Result overdue(UUID orderId) {
		lock(orderId);
		subscription(orderId).overdue(clock.instant());
		return Result.APLICADO;
	}

	/** Pela pessoa, no banco, ou pelo painel. Antes do primeiro pagamento, o pedido cai junto. */
	@Transactional
	public Result canceled(UUID orderId, String reason) {
		Order order = lock(orderId);
		Instant now = clock.instant();
		subscription(orderId).cancel(reason, now);
		if (order.getStatus() == OrderStatus.PENDENTE) {
			order.close(OrderStatus.CANCELADO, reason, now);
		}
		LOGGER.info("[vendas] assinatura do pedido {} cancelada: {}", order.getCode(), reason);
		return Result.APLICADO;
	}

	@Transactional
	public void valueSynced(UUID orderId) {
		lock(orderId);
		subscription(orderId).valueSynced(clock.instant());
	}

	@Transactional
	public void checked(UUID orderId) {
		Instant now = clock.instant();
		lock(orderId).checked(now);
		subscriptions.findByOrderId(orderId).ifPresent(subscription -> subscription.checked(now));
	}

	@Transactional(readOnly = true)
	public Optional<UUID> findOrder(String wooviSubscriptionId, String correlationId) {
		Optional<UUID> found = wooviSubscriptionId == null ? Optional.empty()
				: subscriptions.findOrderIdByWooviId(wooviSubscriptionId);
		return found.or(() -> parse(correlationId).filter(orders::existsById));
	}

	private static Optional<UUID> parse(String value) {
		try {
			return value == null ? Optional.empty() : Optional.of(UUID.fromString(value));
		}
		catch (IllegalArgumentException notOurs) {
			return Optional.empty();
		}
	}

	private Order lock(UUID orderId) {
		return orders.lockById(orderId).orElseThrow(() -> ApiException.notFound("Pedido não encontrado."));
	}

	private Subscription subscription(UUID orderId) {
		return subscriptions.findByOrderId(orderId)
				.orElseThrow(() -> ApiException.conflict("SEM_ASSINATURA", "Esse pedido não é de assinatura."));
	}
}
