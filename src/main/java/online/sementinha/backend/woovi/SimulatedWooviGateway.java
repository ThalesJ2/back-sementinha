package online.sementinha.backend.woovi;

import java.time.Duration;
import java.util.List;

import online.sementinha.backend.sales.Order;

/** WOOVI_SIMULATED=true: um Pix de mentira, para testar o caminho todo sem conta na Woovi. */
public class SimulatedWooviGateway implements WooviGateway {

	@Override
	public Charge createCharge(Order order, Duration ttl) {
		return simulated(order);
	}

	@Override
	public Charge createSubscription(Order order, Address address) {
		return simulated(order);
	}

	private static Charge simulated(Order order) {
		return new Charge("simulado-" + order.getId(), "PIX-SIMULADO-NAO-PAGUE-" + order.getCode(), null);
	}

	@Override
	public ChargeState findCharge(Order order) {
		return new ChargeState("ACTIVE", order.getAmountCents(), null);
	}

	@Override
	public List<Installment> findInstallments(String subscriptionId) {
		return List.of();
	}

	@Override
	public void changeValue(String subscriptionId, long valueCents) {
		// nada a mudar
	}

	@Override
	public void cancelSubscription(String subscriptionId) {
		// nada a cancelar
	}
}
