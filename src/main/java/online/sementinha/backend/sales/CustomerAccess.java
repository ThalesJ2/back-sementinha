package online.sementinha.backend.sales;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import online.sementinha.backend.customers.Customer;
import online.sementinha.backend.customers.CustomerService;

import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;

/** O que uma conta comprou e o que isso libera agora. */
@Service
public class CustomerAccess {

	/** Cada desenho comprado e um pedido: uma familia pode ter dezenas. */
	private static final Limit LIMIT = Limit.of(1000);
	private static final Comparator<Access> LONGEST =
			Comparator.comparing(Access::validUntil, Comparator.nullsLast(Comparator.naturalOrder()));

	private final CustomerService customers;
	private final OrderRepository orders;
	private final OrderView view;

	public CustomerAccess(CustomerService customers, OrderRepository orders, OrderView view) {
		this.customers = customers;
		this.orders = orders;
		this.view = view;
	}

	List<Order> orders(UUID customerId) {
		Customer customer = customers.get(customerId);
		return orders.findOwned(customer.getId(), customer.provenEmail(), LIMIT);
	}

	/** So o que esta liberado, por chave; comprado duas vezes, vale o prazo maior. */
	public Map<String, Access> granted(UUID customerId) {
		return orders(customerId).stream().map(view::access).filter(Access::granted)
				.collect(Collectors.toMap(Access::accessKey, access -> access,
						(one, other) -> LONGEST.compare(one, other) >= 0 ? one : other));
	}
}
