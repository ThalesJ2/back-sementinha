package online.sementinha.backend.sales;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import online.sementinha.backend.catalog.PaymentMethod;
import online.sementinha.backend.catalog.Product;
import online.sementinha.backend.catalog.ProductRepository;
import online.sementinha.backend.catalog.ProductStatus;
import online.sementinha.backend.coupons.Coupon;
import online.sementinha.backend.coupons.CouponService;
import online.sementinha.backend.coupons.Price;
import online.sementinha.backend.shared.ApiException;
import online.sementinha.backend.shared.Cpf;
import online.sementinha.backend.tracking.Attribution;
import online.sementinha.backend.tracking.TrackingService;
import online.sementinha.backend.woovi.WooviException;
import online.sementinha.backend.woovi.WooviGateway;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class CheckoutService {

	/** Sem 0/O, 1/I/L: o codigo pode ser ditado por telefone. */
	private static final String CODE_ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ";
	private static final SecureRandom RANDOM = new SecureRandom();

	private final ProductRepository products;
	private final OrderRepository orders;
	private final SubscriptionRepository subscriptions;
	private final CouponService coupons;
	private final SalesLedger ledger;
	private final TrackingService tracking;
	private final WooviGateway woovi;
	private final CheckoutProperties properties;
	private final TransactionTemplate transaction;
	private final Clock clock;

	public CheckoutService(ProductRepository products, OrderRepository orders, SubscriptionRepository subscriptions,
			CouponService coupons, SalesLedger ledger, TrackingService tracking, WooviGateway woovi, CheckoutProperties properties,
			TransactionTemplate transaction, Clock clock) {
		this.products = products;
		this.orders = orders;
		this.subscriptions = subscriptions;
		this.coupons = coupons;
		this.ledger = ledger;
		this.tracking = tracking;
		this.woovi = woovi;
		this.properties = properties;
		this.transaction = transaction;
		this.clock = clock;
	}

	public record Quote(PaymentMethod method, Price price) {
	}

	public Quote quote(String productSlug, PaymentMethod requested, String couponCode, CouponService.Person person) {
		Product product = product(productSlug);
		PaymentMethod method = method(product, requested);
		return new Quote(method, coupons.quote(product, method, couponCode, person));
	}

	private Product product(String slug) {
		return products.findBySlugAndStatus(slug, ProductStatus.ATIVO)
				.orElseThrow(() -> ApiException.notFound("Produto não encontrado."));
	}

	private static PaymentMethod method(Product product, PaymentMethod requested) {
		List<PaymentMethod> accepted = product.getPaymentMethods();
		if (requested != null && !accepted.contains(requested)) {
			throw ApiException.invalid("Esse produto não aceita essa forma de pagamento.");
		}
		return requested == null ? accepted.getFirst() : requested;
	}

	/**
	 * Grava o pedido, pede o Pix e so entao responde. O pedido vem antes para
	 * nunca existir uma cobranca na Woovi que o sistema nao conheca.
	 *
	 * @param idempotencyKey repetir a mesma chave devolve o mesmo pedido (clique duplo, internet que caiu)
	 * @param customerId     a conta de quem comprou logado; null sem login
	 */
	public Order checkout(CheckoutController.CheckoutRequest request, String idempotencyKey, UUID customerId) {
		String key = idempotencyKey == null || idempotencyKey.isBlank() ? null : idempotencyKey.strip();
		if (key != null && key.length() > 100) {
			throw ApiException.invalid("Idempotency-Key muito longa.");
		}
		Optional<Order> repeated = key == null ? Optional.empty() : orders.findByIdempotencyKey(key);
		if (repeated.isPresent()) {
			return repeat(repeated.get(), request);
		}
		Product product = product(request.productSlug());
		PaymentMethod method = method(product, request.paymentMethod());
		Order.Buyer buyer = buyer(request.buyer());
		boolean subscription = method == PaymentMethod.PIX_AUTOMATICO;
		WooviGateway.Address address = subscription ? address(request.buyer(), buyer) : null;

		Order order;
		try {
			order = create(product, method, buyer, key, request, customerId);
		}
		catch (DataIntegrityViolationException concurrent) {
			// O mesmo clique duas vezes, ao mesmo tempo: o outro gravou primeiro.
			return repeat(Optional.ofNullable(key).flatMap(orders::findByIdempotencyKey)
					.orElseThrow(() -> concurrent), request);
		}
		try {
			WooviGateway.Charge charge = subscription ? woovi.createSubscription(order, address)
					: woovi.createCharge(order, properties.chargeTtl());
			ledger.chargeCreated(order.getId(), charge.wooviId(), charge.brCode(), charge.paymentLinkUrl());
		}
		catch (WooviException refused) {
			ledger.close(order.getId(), OrderStatus.FALHOU, refused.reason());
			throw refused;
		}
		return get(order.getId());
	}

	private Order create(Product product, PaymentMethod method, Order.Buyer buyer, String key,
			CheckoutController.CheckoutRequest request, UUID customerId) {
		boolean subscription = method == PaymentMethod.PIX_AUTOMATICO;
		Attribution attribution = tracking.attributionOf(request.visitorId());
		Duration ttl = subscription ? properties.subscriptionApprovalTtl() : properties.chargeTtl();
		return transaction.execute(status -> {
			Instant now = clock.instant();
			Price price = coupons.reserve(product, method, request.couponCode(),
					new CouponService.Person(buyer.email(), buyer.cpf(), customerId));
			Order saved = orders.saveAndFlush(new Order(newCode(), product, method, price, buyer, customerId, key,
					request.visitorId(), attribution, now.plus(ttl), now));
			if (subscription) {
				subscriptions.save(new Subscription(saved, now));
			}
			return saved;
		});
	}

	private static Order repeat(Order order, CheckoutController.CheckoutRequest request) {
		if (!order.getProductSlug().equals(request.productSlug())
				|| !order.getBuyerEmail().equals(email(request.buyer().email()))
				|| !Objects.equals(order.getCouponCode(), Coupon.normalize(request.couponCode()))
				|| request.paymentMethod() != null && request.paymentMethod() != order.getPaymentMethod()) {
			throw ApiException.conflict("CHAVE_REPETIDA", "Essa Idempotency-Key já foi usada em outra compra.");
		}
		if (order.getStatus() == OrderStatus.FALHOU) {
			throw ApiException.conflict("PEDIDO_FALHOU", "Esse pedido falhou. Tente de novo com outra Idempotency-Key.");
		}
		return order;
	}

	public Order get(UUID id) {
		return orders.findById(id).orElseThrow(() -> ApiException.notFound("Pedido não encontrado."));
	}

	/** O que esse e-mail ja comprou. Exige tambem o CPF da compra ou o codigo do pedido. */
	public List<Order> restore(String email, String document) {
		String code = document.strip().toUpperCase(Locale.ROOT);
		String digits = document.replaceAll("\\D", "");
		return orders.findByBuyerEmailAndStatus(email(email), OrderStatus.PAGO).stream()
				.filter(order -> order.getCode().equals(code)
						|| order.getBuyerCpf() != null && order.getBuyerCpf().equals(digits))
				.toList();
	}

	/** Traz para a conta as compras sem dono que esses dados provam. */
	public void claim(String email, String document, UUID customerId) {
		List<UUID> found = restore(email, document).stream().map(Order::getId).toList();
		transaction.executeWithoutResult(status -> found.forEach(id -> orders.lockById(id)
				.filter(order -> order.getCustomerId() == null).ifPresent(order -> order.assign(customerId))));
	}

	private static String email(String value) {
		return value.strip().toLowerCase(Locale.ROOT);
	}

	private static Order.Buyer buyer(CheckoutController.BuyerRequest buyer) {
		return new Order.Buyer(buyer.name().strip(), email(buyer.email()), Cpf.parse(buyer.cpf()),
				phone(buyer.phone()));
	}

	/** Com DDD; guardado no formato da Woovi, 55 + DDD + numero. */
	static String phone(String value) {
		if (value == null || value.isBlank()) {
			return null;
		}
		String digits = value.replaceAll("\\D", "");
		if (digits.length() > 11 && digits.startsWith("55")) {
			digits = digits.substring(2);
		}
		if (!digits.matches("[1-9]{2}\\d{8,9}")) {
			throw ApiException.invalid("Telefone inválido: informe o DDD e o número.");
		}
		return "55" + digits;
	}

	private static WooviGateway.Address address(CheckoutController.BuyerRequest request, Order.Buyer buyer) {
		if (buyer.cpf() == null || buyer.phone() == null || request.address() == null) {
			throw ApiException.invalid("O Pix Automático pede CPF, telefone e endereço.");
		}
		CheckoutController.AddressRequest address = request.address();
		return new WooviGateway.Address(address.zipcode().replaceAll("\\D", ""), address.street().strip(),
				address.number().strip(), address.neighborhood().strip(), address.city().strip(),
				address.state().toUpperCase(Locale.ROOT), address.complement() == null ? "" : address.complement().strip());
	}

	private static String newCode() {
		StringBuilder code = new StringBuilder("SEM-");
		for (int i = 0; i < 8; i++) {
			code.append(CODE_ALPHABET.charAt(RANDOM.nextInt(CODE_ALPHABET.length())));
		}
		return code.toString();
	}
}
