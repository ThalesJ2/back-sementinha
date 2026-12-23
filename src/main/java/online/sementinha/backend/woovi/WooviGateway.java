package online.sementinha.backend.woovi;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import online.sementinha.backend.sales.Order;

/** O que o sistema pede a Woovi. Toda falha vira {@link WooviException}. */
public interface WooviGateway {

	Charge createCharge(Order order, Duration ttl);

	Charge createSubscription(Order order, Address address);

	ChargeState findCharge(Order order);

	List<Installment> findInstallments(String subscriptionId);

	/** Vale a partir da proxima cobranca. */
	void changeValue(String subscriptionId, long valueCents);

	void cancelSubscription(String subscriptionId);

	record Charge(String wooviId, String brCode, String paymentLinkUrl) {
	}

	record ChargeState(String status, Long valueCents, Instant paidAt) {

		public boolean paid() {
			return "COMPLETED".equals(status);
		}
	}

	record Installment(String wooviId, Integer number, String status, Long valueCents) {

		public boolean paid() {
			return "COMPLETED".equals(status);
		}
	}

	/** Vai para a Woovi e nao fica guardado aqui. */
	record Address(String zipcode, String street, String number, String neighborhood, String city, String state,
			String complement) {
	}
}
