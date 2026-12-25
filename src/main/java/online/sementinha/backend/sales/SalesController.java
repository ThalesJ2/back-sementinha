package online.sementinha.backend.sales;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.persistence.criteria.Predicate;

import online.sementinha.backend.SementinhaApplication;
import online.sementinha.backend.catalog.BillingFrequency;
import online.sementinha.backend.catalog.BillingType;
import online.sementinha.backend.catalog.PaymentMethod;
import online.sementinha.backend.downloads.DownloadCounter;
import online.sementinha.backend.downloads.DownloadLinks;
import online.sementinha.backend.shared.ApiException;
import online.sementinha.backend.shared.Cpf;
import online.sementinha.backend.shared.PageResponse;
import online.sementinha.backend.woovi.Reconciliation;
import online.sementinha.backend.tracking.Channel;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin")
@Tag(name = "Painel · Vendas")
public class SalesController {

	private static final Logger LOGGER = LoggerFactory.getLogger(SalesController.class);
	private static final int EXPORT_LIMIT = 10_000;
	private static final DateTimeFormatter DATE_TIME =
			DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(SementinhaApplication.ZONE);

	private final OrderRepository orders;
	private final SubscriptionRepository subscriptions;
	private final PaymentRepository payments;
	private final SubscriptionCancellation cancellation;
	private final Reconciliation reconciliation;
	private final OrderView view;
	private final DownloadCounter downloads;

	public SalesController(OrderRepository orders, SubscriptionRepository subscriptions, PaymentRepository payments,
			SubscriptionCancellation cancellation, Reconciliation reconciliation, OrderView view,
			DownloadCounter downloads) {
		this.orders = orders;
		this.subscriptions = subscriptions;
		this.payments = payments;
		this.cancellation = cancellation;
		this.reconciliation = reconciliation;
		this.view = view;
		this.downloads = downloads;
	}

	public record OrderItem(UUID id, String code, OrderStatus status, String productName, BillingType billingType,
			BillingFrequency frequency, PaymentMethod paymentMethod, long amountCents, String couponCode,
			String buyerName, String buyerEmail, String source, Instant createdAt, Instant paidAt) {

		static OrderItem of(Order order) {
			return new OrderItem(order.getId(), order.getCode(), order.getStatus(), order.getProductName(),
					order.getBillingType(), order.getFrequency(), order.getPaymentMethod(), order.getAmountCents(),
					order.getCouponCode(), order.getBuyerName(),
					order.getBuyerEmail(), order.getUtmSource(), order.getCreatedAt(), order.getPaidAt());
		}
	}

	public record PaymentItem(int installmentNumber, long amountCents, Instant paidAt) {
	}

	public record SubscriptionItem(UUID id, SubscriptionStatus status, UUID orderId, String orderCode,
			String productName, BillingFrequency frequency,
			@Schema(description = "Primeira cobrança.") long amountCents,
			@Schema(description = "As próximas cobranças.") long renewalCents,
			@Schema(description = "Quantas cobranças já foram pagas.") long paidInstallments,
			String buyerName, String buyerEmail, Instant currentPeriodEnd, Instant canceledAt, String cancelReason, Instant createdAt) {

		static SubscriptionItem of(Subscription subscription, long paidInstallments) {
			Order order = subscription.getOrder();
			return new SubscriptionItem(subscription.getId(), subscription.getStatus(), order.getId(), order.getCode(),
					order.getProductName(), order.getFrequency(), order.getAmountCents(), order.getRenewalCents(),
					paidInstallments, order.getBuyerName(), order.getBuyerEmail(), subscription.getCurrentPeriodEnd(), subscription.getCanceledAt(),
					subscription.getCancelReason(), subscription.getCreatedAt());
		}
	}

	public record OrderDetails(OrderItem order, String buyerCpf, String buyerPhone, String medium, String campaign,
			String content, String term, Channel channel,
			long listPriceCents, long discountCents, boolean buyerHasAccount,
			String failureReason, Instant expiresAt, Access access, List<PaymentItem> payments,
			SubscriptionItem subscription,
			@Schema(description = "Link do ZIP para mandar a quem comprou.", nullable = true) DownloadLinks.Download download,
			DownloadCounter.Total downloads) {
	}

	@GetMapping("/orders")
	@Operation(summary = "Lista as vendas, da mais nova para a mais antiga")
	PageResponse<OrderItem> orders(@RequestParam(required = false) OrderStatus status,
			@RequestParam(required = false) BillingType type,
			@Parameter(description = "Nome, e-mail ou código") @RequestParam(required = false) String q,
			@Parameter(description = "Primeiro dia (AAAA-MM-DD)") @RequestParam(required = false) LocalDate from,
			@Parameter(description = "Último dia, incluído") @RequestParam(required = false) LocalDate to,
			@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
		return PageResponse.of(orders.findAll(filter(status, type, q, from, to), PageRequest.of(Math.max(page, 0),
				Math.clamp(size, 1, 100), Sort.by(Sort.Direction.DESC, "createdAt"))), OrderItem::of);
	}

	@GetMapping("/orders/{id}")
	@Operation(summary = "Detalhes de uma venda", description = "O CPF vem mascarado.")
	OrderDetails order(@PathVariable UUID id) {
		Order order = orders.findById(id).orElseThrow(() -> ApiException.notFound("Pedido não encontrado."));
		Access access = view.access(order);
		return new OrderDetails(OrderItem.of(order), Cpf.mask(order.getBuyerCpf()), order.getBuyerPhone(),
				order.getUtmMedium(), order.getUtmCampaign(), order.getUtmContent(), order.getUtmTerm(),
				order.getChannel(), order.getListPriceCents(), order.getDiscountCents(),
				order.getCustomerId() != null, order.getFailureReason(), order.getExpiresAt(),
				access,
				payments.findByOrderIdOrderByInstallmentNumber(id).stream().map(payment -> new PaymentItem(
						payment.getInstallmentNumber(), payment.getAmountCents(), payment.getPaidAt())).toList(),
				subscriptions.findByOrderId(id).flatMap(found -> subscriptions.findWithOrderById(found.getId()))
						.map(this::item).orElse(null), view.download(order, access), downloads.total(id));
	}

	@PostMapping("/orders/{id}/sync")
	@Operation(summary = "Confere o pagamento na Woovi agora", description = "O sistema já faz isso sozinho; use quando a pessoa disser que pagou e o pedido ainda não mudou.")
	OrderDetails sync(@PathVariable UUID id) {
		reconciliation.check(id);
		return order(id);
	}

	@GetMapping(path = "/orders/export.csv", produces = "text/csv")
	@Operation(summary = "Baixa as vendas em planilha", description = "Abre no Excel. Até 10 mil linhas; use os filtros de data para dividir.")
	ResponseEntity<byte[]> export(@RequestParam(required = false) OrderStatus status,
			@RequestParam(required = false) BillingType type, @RequestParam(required = false) String q,
			@RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate to) {
		// O BOM faz o Excel mostrar os acentos.
		StringBuilder csv = new StringBuilder("\uFEFFCódigo;Data;Situação;Produto;Tipo;Valor;Comprador;E-mail;Origem;Pago em;Pagamento;Cupom;Desconto\r\n");
		orders.findAll(filter(status, type, q, from, to), PageRequest.of(0, EXPORT_LIMIT,
				Sort.by(Sort.Direction.DESC, "createdAt"))).forEach(order -> csv
						.append(String.join(";", order.getCode(), DATE_TIME.format(order.getCreatedAt()),
								order.getStatus().name(), cell(order.getProductName()), order.getBillingType().name(),
								String.format(Locale.of("pt", "BR"), "%.2f", order.getAmountCents() / 100.0),
								cell(order.getBuyerName()), cell(order.getBuyerEmail()), cell(order.getUtmSource()),
								order.getPaidAt() == null ? "" : DATE_TIME.format(order.getPaidAt()),
								order.getPaymentMethod().name(), order.getCouponCode() == null ? "" : cell(order.getCouponCode()),
								String.format(Locale.of("pt", "BR"), "%.2f", order.getDiscountCents() / 100.0)))
						.append("\r\n"));
		return ResponseEntity.ok()
				.contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
				.header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=vendas-sementinha.csv")
				.body(csv.toString().getBytes(StandardCharsets.UTF_8));
	}

	@GetMapping("/subscriptions")
	@Operation(summary = "Lista as assinaturas do Pix Automático")
	PageResponse<SubscriptionItem> subscriptions(@RequestParam(required = false) SubscriptionStatus status,
			@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
		Page<Subscription> found = subscriptions.search(status, PageRequest.of(Math.max(page, 0),
				Math.clamp(size, 1, 100), Sort.by(Sort.Direction.DESC, "createdAt")));
		Map<UUID, Long> paid = payments.countByOrders(found.map(subscription -> subscription.getOrder().getId()).toList())
				.stream().collect(Collectors.toMap(PaymentRepository.Count::getOrderId, PaymentRepository.Count::getTotal));
		return PageResponse.of(found, subscription -> SubscriptionItem.of(subscription,
				paid.getOrDefault(subscription.getOrder().getId(), 0L)));
	}

	@PostMapping("/subscriptions/{id}/cancel")
	@Operation(summary = "Cancela o Pix Automático", description = "Cancela na Woovi e aqui. Não devolve dinheiro: a pessoa usa até o fim do período já pago. Não dá para desfazer.")
	SubscriptionItem cancel(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
		cancellation.cancel(find(id), "Cancelada pelo painel");
		LOGGER.info("[painel] admin {} cancelou a assinatura {}", jwt.getSubject(), id);
		return item(find(id));
	}

	private SubscriptionItem item(Subscription subscription) {
		return SubscriptionItem.of(subscription,
				payments.findByOrderIdOrderByInstallmentNumber(subscription.getOrder().getId()).size());
	}

	private Subscription find(UUID id) {
		return subscriptions.findWithOrderById(id)
				.orElseThrow(() -> ApiException.notFound("Assinatura não encontrada."));
	}

	/** Aspas para o separador e apostrofo para o Excel nao executar um nome como formula. */
	private static String cell(String value) {
		String safe = !value.isEmpty() && "=+-@\t\r".indexOf(value.charAt(0)) >= 0 ? "'" + value : value;
		return '"' + safe.replace("\"", "\"\"") + '"';
	}

	private static Specification<Order> filter(OrderStatus status, BillingType type, String q, LocalDate from,
			LocalDate to) {
		return (order, query, builder) -> {
			List<Predicate> all = new ArrayList<>();
			if (status != null) {
				all.add(builder.equal(order.get("status"), status));
			}
			if (type != null) {
				all.add(builder.equal(order.get("billingType"), type));
			}
			if (from != null) {
				all.add(builder.greaterThanOrEqualTo(order.<Instant>get("createdAt"),
						from.atStartOfDay(SementinhaApplication.ZONE).toInstant()));
			}
			if (to != null) {
				all.add(builder.lessThan(order.<Instant>get("createdAt"),
						to.plusDays(1).atStartOfDay(SementinhaApplication.ZONE).toInstant()));
			}
			if (q != null && !q.isBlank()) {
				String like = "%" + q.strip().toLowerCase(Locale.ROOT).replaceAll("([\\\\%_])", "\\\\$1") + "%";
				all.add(builder.or(
						builder.like(builder.lower(order.get("buyerName")), like, '\\'),
						builder.like(order.get("buyerEmail"), like, '\\'),
						builder.like(builder.lower(order.get("code")), like, '\\')));
			}
			return builder.and(all.toArray(Predicate[]::new));
		};
	}
}
