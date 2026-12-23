package online.sementinha.backend.woovi;

import java.util.UUID;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import online.sementinha.backend.sales.Order;
import online.sementinha.backend.sales.OrderRepository;
import online.sementinha.backend.sales.PaymentRepository;
import online.sementinha.backend.sales.SalesLedger;
import online.sementinha.backend.shared.ApiException;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** So existe com WOOVI_SIMULATED=true, que nao liga junto com um AppID de verdade. */
@RestController
@ConditionalOnProperty("sementinha.woovi.simulated")
@Tag(name = "Woovi")
public class SimulationController {

	private final OrderRepository orders;
	private final PaymentRepository payments;
	private final SalesLedger ledger;

	public SimulationController(OrderRepository orders, PaymentRepository payments, SalesLedger ledger) {
		this.orders = orders;
		this.payments = payments;
		this.ledger = ledger;
	}

	@PostMapping("/api/v1/dev/orders/{id}/pay")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(summary = "Finge que o Pix foi pago (só no modo simulado)", description = "Na assinatura, cada chamada paga a próxima parcela.")
	void pay(@PathVariable UUID id) {
		Order order = orders.findById(id).orElseThrow(() -> ApiException.notFound("Pedido não encontrado."));
		int paid = payments.findByOrderIdOrderByInstallmentNumber(id).size();
		long value = order.isSubscription() && paid > 0 ? order.getRenewalCents() : order.getAmountCents();
		ledger.paid(id, order.isSubscription() ? paid + 1 : null, value, null, null);
	}
}
