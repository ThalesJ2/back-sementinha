package online.sementinha.backend.sales;

import java.time.Duration;
import java.time.Instant;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "O que a compra libera no aplicativo.")
public record Access(
		@Schema(description = "true = pode liberar.") boolean granted,
		@Schema(example = "completa") String accessKey,
		@Schema(description = "Até quando vale; null = para sempre.", nullable = true) Instant validUntil) {

	/** A regra de acesso fica toda aqui: site, aplicativo e painel usam esta conta. */
	static Access of(Order order, Subscription subscription, Duration grace, Instant now) {
		if (order.getStatus() != OrderStatus.PAGO) {
			return new Access(false, order.getAccessKey(), null);
		}
		if (subscription == null) {
			Instant until = order.getAccessUntil();
			return new Access(until == null || now.isBefore(until), order.getAccessKey(), until);
		}
		Instant end = subscription.getCurrentPeriodEnd();
		if (end != null && subscription.getStatus() != SubscriptionStatus.CANCELADA) {
			end = end.plus(grace);
		}
		return new Access(end != null && now.isBefore(end), order.getAccessKey(), end);
	}
}
