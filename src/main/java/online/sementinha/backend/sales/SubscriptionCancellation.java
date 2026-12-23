package online.sementinha.backend.sales;

import online.sementinha.backend.shared.ApiException;
import online.sementinha.backend.woovi.WooviGateway;

import org.springframework.stereotype.Service;

/** O mesmo cancelamento para o painel e para a propria pessoa. */
@Service
public class SubscriptionCancellation {

	private final WooviGateway woovi;
	private final SalesLedger ledger;

	public SubscriptionCancellation(WooviGateway woovi, SalesLedger ledger) {
		this.woovi = woovi;
		this.ledger = ledger;
	}

	void cancel(Subscription subscription, String reason) {
		if (subscription.getStatus() == SubscriptionStatus.CANCELADA) {
			return;
		}
		if (subscription.getWooviId() == null) {
			throw ApiException.conflict("SEM_ASSINATURA_WOOVI", "Essa assinatura não chegou a ser criada na Woovi.");
		}
		// Primeiro na Woovi: se ela recusar, aqui continua ativa, porque o banco continuaria cobrando.
		woovi.cancelSubscription(subscription.getWooviId());
		ledger.canceled(subscription.getOrder().getId(), reason);
	}
}
