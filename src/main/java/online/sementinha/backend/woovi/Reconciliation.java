package online.sementinha.backend.woovi;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import online.sementinha.backend.sales.CheckoutProperties;
import online.sementinha.backend.sales.Order;
import online.sementinha.backend.sales.OrderRepository;
import online.sementinha.backend.sales.OrderStatus;
import online.sementinha.backend.sales.SalesLedger;
import online.sementinha.backend.sales.Subscription;
import online.sementinha.backend.sales.SubscriptionRepository;
import online.sementinha.backend.shared.ApiException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Pergunta a Woovi o que o webhook nao contou. Se um aviso se perder (servidor
 * fora do ar, webhook mal cadastrado), a venda entra do mesmo jeito.
 */
@Service
public class Reconciliation {

	private static final Logger LOGGER = LoggerFactory.getLogger(Reconciliation.class);
	private static final Limit BATCH = Limit.of(50);
	private static final Duration PENDING_INTERVAL = Duration.ofMinutes(10);
	private static final Duration OVERDUE_INTERVAL = Duration.ofHours(12);

	private final OrderRepository orders;
	private final SubscriptionRepository subscriptions;
	private final SalesLedger ledger;
	private final WooviGateway woovi;
	private final CheckoutProperties properties;
	private final Clock clock;

	public Reconciliation(OrderRepository orders, SubscriptionRepository subscriptions, SalesLedger ledger,
			WooviGateway woovi, CheckoutProperties properties, Clock clock) {
		this.orders = orders;
		this.subscriptions = subscriptions;
		this.ledger = ledger;
		this.woovi = woovi;
		this.properties = properties;
		this.clock = clock;
	}

	@Scheduled(fixedDelayString = "${sementinha.reconciliation.delay}", initialDelayString = "30s")
	void run() {
		Instant now = clock.instant();
		List<UUID> pending = orders.findToCheck(now.minus(Duration.ofMinutes(2)), now.minus(PENDING_INTERVAL), BATCH);
		List<UUID> due = subscriptions.findDueToCheck(now, now.minus(OVERDUE_INTERVAL), BATCH);
		pending.forEach(this::checkQuietly);
		due.forEach(this::checkQuietly);
		restoreFullPrice();
	}

	/** O cupom valia so na primeira cobranca, que ja entrou: as proximas voltam ao preco cheio. Tenta ate a Woovi aceitar. */
	public void restoreFullPrice() {
		for (Subscription subscription : subscriptions.findToSyncValue(BATCH)) {
			Order order = subscription.getOrder();
			try {
				woovi.changeValue(subscription.getWooviId(), order.getRenewalCents());
				ledger.valueSynced(order.getId());
			}
			catch (WooviException refused) {
				LOGGER.error("[conferencia] pedido {}: a assinatura continua com o desconto do cupom, a Woovi nao mudou o valor",
						order.getCode());
			}
		}
	}

	private void checkQuietly(UUID orderId) {
		try {
			check(orderId);
		}
		catch (RuntimeException failure) {
			LOGGER.warn("[conferencia] pedido {} nao conferido: {}", orderId, failure.getClass().getSimpleName());
			ledger.checked(orderId);
		}
	}

	/** Confere um pedido agora. A chamada a Woovi fica fora de transacao, sem segurar o banco. */
	public void check(UUID orderId) {
		Order order = orders.findById(orderId).orElseThrow(() -> ApiException.notFound("Pedido não encontrado."));
		Subscription subscription = subscriptions.findByOrderId(orderId).orElse(null);
		Instant now = clock.instant();
		if (order.getBrCode() == null) {
			// O servidor caiu entre gravar o pedido e receber o Pix: ninguem chegou a ver esse codigo.
			ledger.close(orderId, OrderStatus.FALHOU, "a cobrança não chegou a ser gerada");
		}
		else if (subscription == null) {
			checkCharge(order, now);
		}
		else {
			checkSubscription(order, subscription, now);
		}
		ledger.checked(orderId);
	}

	private void checkCharge(Order order, Instant now) {
		if (order.getStatus() == OrderStatus.PAGO) {
			return;
		}
		WooviGateway.ChargeState state = woovi.findCharge(order);
		if (state.paid() && state.valueCents() != null) {
			ledger.paid(order.getId(), null, state.valueCents(), order.getWooviId(), state.paidAt());
		}
		else if (!state.paid() && ("EXPIRED".equals(state.status()) || expired(order, now))) {
			ledger.close(order.getId(), OrderStatus.EXPIRADO, null);
		}
	}

	private void checkSubscription(Order order, Subscription subscription, Instant now) {
		boolean received = false;
		if (subscription.getWooviId() != null) {
			for (WooviGateway.Installment installment : woovi.findInstallments(subscription.getWooviId())) {
				if (installment.paid() && installment.number() != null && installment.valueCents() != null) {
					received |= ledger.paid(order.getId(), installment.number(), installment.valueCents(),
							installment.wooviId(), null) == SalesLedger.Result.APLICADO;
				}
			}
		}
		if (received) {
			return;
		}
		if (expired(order, now)) {
			ledger.close(order.getId(), OrderStatus.EXPIRADO, null);
		}
		Instant end = subscription.getCurrentPeriodEnd();
		if (end != null && now.isAfter(end.plus(properties.gracePeriod()))) {
			ledger.overdue(order.getId());
		}
	}

	private static boolean expired(Order order, Instant now) {
		return order.getExpiresAt() != null && now.isAfter(order.getExpiresAt());
	}
}
