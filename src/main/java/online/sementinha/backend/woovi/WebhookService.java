package online.sementinha.backend.woovi;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import online.sementinha.backend.sales.OrderStatus;
import online.sementinha.backend.sales.SalesLedger;
import online.sementinha.backend.shared.DatabaseLock;
import online.sementinha.backend.woovi.WebhookEvent.Outcome;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/** Aplica cada aviso da Woovi uma vez. */
@Service
public class WebhookService {

	private static final Logger LOGGER = LoggerFactory.getLogger(WebhookService.class);
	private static final Set<String> PERSONAL = Set.of("customer", "payer", "debtor", "taxid", "cpf", "cnpj", "email",
			"phone", "address", "name", "account", "company", "bankaccount");

	private final WebhookEventRepository repository;
	private final SalesLedger ledger;
	private final DatabaseLock lock;
	private final TransactionTemplate transaction;
	private final JsonMapper json;
	private final Clock clock;

	public WebhookService(WebhookEventRepository repository, SalesLedger ledger, DatabaseLock lock,
			TransactionTemplate transaction, JsonMapper json, Clock clock) {
		this.repository = repository;
		this.ledger = ledger;
		this.lock = lock;
		this.transaction = transaction;
		this.json = json;
		this.clock = clock;
	}

	private record Decision(Outcome outcome, String reason) {

		static Decision ignored(String reason) {
			return new Decision(Outcome.IGNORADO, reason);
		}

		static Decision of(SalesLedger.Result result) {
			return switch (result) {
				case APLICADO -> new Decision(Outcome.PROCESSADO, null);
				case REPETIDO -> new Decision(Outcome.PROCESSADO, "já estava aplicado");
				case RECUSADO -> new Decision(Outcome.REJEITADO, "valor menor que o do pedido ou parcela inválida");
			};
		}
	}

	/** @return false quando deu erro e a Woovi deve enviar de novo */
	public boolean receive(byte[] body) {
		JsonNode payload;
		try {
			payload = json.readTree(body);
		}
		catch (JacksonException notJson) {
			LOGGER.warn("[woovi] aviso que nao e JSON: ignorado");
			return true;
		}
		String event = HttpWooviGateway.text(payload, "event");
		if (event == null || event.length() > 100) {
			LOGGER.info("[woovi] aviso sem tipo (teste do cadastro): ignorado");
			return true;
		}
		String correlationId = correlationId(payload);
		String key = key(event, payload, body);
		try {
			transaction.executeWithoutResult(status -> process(event, key, correlationId, payload));
			return true;
		}
		catch (RuntimeException failure) {
			LOGGER.error("[woovi] aviso {} falhou; a Woovi vai reenviar", event, failure);
			transaction.executeWithoutResult(status -> save(key, event, correlationId, payload,
					new Decision(Outcome.FALHOU, failure.getClass().getSimpleName())));
			return false;
		}
	}

	private void process(String event, String key, String correlationId, JsonNode payload) {
		lock.acquire("webhook:" + key);
		if (repository.findByIdempotencyKey(key).filter(WebhookEvent::isSettled).isPresent()) {
			LOGGER.info("[woovi] aviso {} repetido: ignorado", event);
			return;
		}
		Decision decision = apply(event, payload, correlationId);
		save(key, event, correlationId, payload, decision);
		LOGGER.info("[woovi] aviso {} correlationID={} -> {} {}", event, correlationId, decision.outcome(),
				decision.reason() == null ? "" : decision.reason());
	}

	private Decision apply(String event, JsonNode payload, String correlationId) {
		return switch (event) {
			// O segundo e o mesmo pagamento feito por outra pessoa (o pai pagando pela mae, por exemplo).
			case "OPENPIX:CHARGE_COMPLETED", "OPENPIX:CHARGE_COMPLETED_NOT_SAME_CUSTOMER_PAYER" -> {
				JsonNode charge = payload.path("charge");
				Long value = HttpWooviGateway.number(charge, "value");
				yield withOrder(null, correlationId, order -> value == null
						? new Decision(Outcome.REJEITADO, "aviso sem valor")
						: Decision.of(ledger.paid(order, null, value, HttpWooviGateway.text(charge, "globalID"),
								HttpWooviGateway.instant(HttpWooviGateway.text(charge, "paidAt")))));
			}
			case "OPENPIX:CHARGE_EXPIRED" -> withOrder(null, correlationId,
					order -> Decision.of(ledger.close(order, OrderStatus.EXPIRADO, null)));
			case "PIX_AUTOMATIC_APPROVED" -> withOrder(HttpWooviGateway.text(payload, "globalID"), correlationId,
					order -> Decision.of(ledger.approved(order)));
			case "PIX_AUTOMATIC_REJECTED" -> withOrder(HttpWooviGateway.text(payload, "globalID"), correlationId,
					order -> Decision.of(ledger.canceled(order, "Pix Automático recusado ou cancelado no banco")));
			case "PIX_AUTOMATIC_COBR_COMPLETED" -> {
				Long number = HttpWooviGateway.number(payload, "installmentNumber");
				Long value = HttpWooviGateway.number(payload, "value");
				if (number == null || value == null) {
					yield Decision.ignored("parcela sem número ou valor: a conferência automática busca na Woovi");
				}
				yield withOrder(HttpWooviGateway.text(payload, "paymentSubscriptionGlobalID"), correlationId,
						order -> Decision.of(ledger.paid(order, number.intValue(), value,
								HttpWooviGateway.text(payload, "globalID"), null)));
			}
			case "PIX_AUTOMATIC_COBR_REJECTED" -> withOrder(
					HttpWooviGateway.text(payload, "paymentSubscriptionGlobalID"), correlationId,
					order -> Decision.of(ledger.overdue(order)));
			default -> Decision.ignored("evento sem ação");
		};
	}

	private Decision withOrder(String subscriptionId, String correlationId,
			java.util.function.Function<UUID, Decision> action) {
		Optional<UUID> order = ledger.findOrder(subscriptionId, correlationId);
		return order.map(action).orElseGet(() -> Decision.ignored("nenhum pedido com esse id"));
	}

	private void save(String key, String event, String correlationId, JsonNode payload, Decision decision) {
		WebhookEvent record = repository.findByIdempotencyKey(key).orElseGet(() -> new WebhookEvent(key, event,
				correlationId, withoutPersonalData(payload).toString(), clock.instant()));
		record.resolve(decision.outcome(), decision.reason());
		repository.save(record);
	}

	private static String correlationId(JsonNode payload) {
		String charge = HttpWooviGateway.text(payload.path("charge"), "correlationID");
		String value = charge != null ? charge : HttpWooviGateway.text(payload, "correlationID");
		return value != null && value.length() > 200 ? value.substring(0, 200) : value;
	}

	/** O reenvio do mesmo aviso tem os mesmos ids; sem id nenhum, vale o corpo. */
	private static String key(String event, JsonNode payload, byte[] body) {
		String charge = HttpWooviGateway.text(payload.path("charge"), "globalID");
		String id = charge != null ? charge : HttpWooviGateway.text(payload, "globalID");
		String correlation = correlationId(payload);
		if (id == null && correlation == null || id != null && id.length() > 200) {
			return event + "|" + sha256(body);
		}
		return event + "|" + id + "|" + correlation;
	}

	private static String sha256(byte[] body) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body));
		}
		catch (NoSuchAlgorithmException impossible) {
			throw new IllegalStateException(impossible);
		}
	}

	static JsonNode withoutPersonalData(JsonNode node) {
		if (node instanceof ObjectNode object) {
			ObjectNode clean = object.objectNode();
			object.properties().forEach(field -> {
				if (!PERSONAL.contains(field.getKey().toLowerCase(Locale.ROOT))) {
					clean.set(field.getKey(), withoutPersonalData(field.getValue()));
				}
			});
			return clean;
		}
		if (node instanceof ArrayNode array) {
			ArrayNode clean = array.arrayNode();
			array.forEach(item -> clean.add(withoutPersonalData(item)));
			return clean;
		}
		return node;
	}
}
