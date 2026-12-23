package online.sementinha.backend.woovi;

import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import online.sementinha.backend.sales.Order;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import tools.jackson.databind.JsonNode;

/** API da Woovi/OpenPix: https://developers.woovi.com/api */
public class HttpWooviGateway implements WooviGateway {

	private static final Logger LOGGER = LoggerFactory.getLogger(HttpWooviGateway.class);
	private static final DateTimeFormatter DATE =
			DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);
	/** Dias entre gerar e vencer cada parcela; 3 e o minimo da Woovi. */
	private static final int DAY_DUE = 3;

	private final RestClient client;
	private final WooviProperties properties;
	private final Clock clock;

	public HttpWooviGateway(WooviProperties properties, Clock clock) {
		this.properties = properties;
		this.clock = clock;
		HttpClient http = HttpClient.newBuilder()
				.version(HttpClient.Version.HTTP_1_1)
				.connectTimeout(Duration.ofSeconds(5))
				.build();
		JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
		factory.setReadTimeout(Duration.ofSeconds(20));
		this.client = RestClient.builder()
				.requestFactory(factory)
				.baseUrl(properties.baseUrl() + "/api/v1")
				.defaultHeader(HttpHeaders.AUTHORIZATION, properties.appId())
				// A Cloudflare na frente da Woovi recusa o nome padrao do Java vindo de servidor em nuvem.
				.defaultHeader(HttpHeaders.USER_AGENT, "Sementinha-Backend/1.0")
				.defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
				.build();
	}

	@Override
	public Charge createCharge(Order order, Duration ttl) {
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("correlationID", order.getId().toString());
		body.put("value", order.getAmountCents());
		body.put("comment", order.getProductName());
		body.put("expiresIn", ttl.toSeconds());
		body.put("customer", customer(order));
		// return_existing: repetir o mesmo pedido devolve a mesma cobranca, nunca cria outra.
		JsonNode charge = call("POST /charge", order.getId().toString(), http -> http.post()
				.uri("/charge?return_existing=true").contentType(MediaType.APPLICATION_JSON).body(body)
				.retrieve().body(JsonNode.class)).path("charge");
		return charge(text(charge, "globalID"), text(charge, "brCode"), text(charge, "paymentLinkUrl"));
	}

	@Override
	public Charge createSubscription(Order order, Address address) {
		Map<String, Object> customer = customer(order);
		customer.put("address", address);
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("correlationID", order.getId().toString());
		body.put("name", order.getProductName());
		body.put("value", order.getAmountCents());
		body.put("customer", customer);
		body.put("type", "PIX_RECURRING");
		body.put("frequency", order.getFrequency().wooviName());
		body.put("dayGenerateCharge", DATE.format(clock.instant()));
		body.put("dayDue", DAY_DUE);
		// A primeira cobranca e paga na hora da aprovacao. minimumValue e o piso do limite que a pessoa escolhe no
		// banco, nao da cobranca: com cupom so na primeira, o limite ja nasce cabendo o preco cheio das proximas.
		body.put("pixRecurringOptions", Map.of("journey", "PAYMENT_ON_APPROVAL", "retryPolicy", "THREE_RETRIES_7_DAYS",
				"minimumValue", order.getRenewalCents()));
		JsonNode subscription = call("POST /subscriptions", order.getId().toString(), http -> http.post()
				.uri("/subscriptions").contentType(MediaType.APPLICATION_JSON).body(body)
				.retrieve().body(JsonNode.class)).path("subscription");
		String brCode = text(subscription.path("pixRecurring"), "emv");
		return charge(text(subscription, "globalID"),
				brCode != null ? brCode : text(subscription.path("pixRecurringOptions"), "emv"),
				text(subscription, "paymentLinkUrl"));
	}

	private static Charge charge(String wooviId, String brCode, String link) {
		if (brCode == null) {
			throw new WooviException("a Woovi respondeu sem o Pix copia e cola");
		}
		return new Charge(wooviId, brCode, link);
	}

	@Override
	public ChargeState findCharge(Order order) {
		String id = order.getId().toString();
		JsonNode charge = call("GET /charge", id, http -> http.get().uri("/charge/{id}", id)
				.retrieve().body(JsonNode.class)).path("charge");
		return new ChargeState(text(charge, "status"), number(charge, "value"), instant(text(charge, "paidAt")));
	}

	@Override
	public List<Installment> findInstallments(String subscriptionId) {
		JsonNode body = call("GET /subscriptions/installments", subscriptionId, http -> http.get()
				.uri("/subscriptions/{id}/installments", subscriptionId).retrieve().body(JsonNode.class));
		List<Installment> installments = new ArrayList<>();
		for (JsonNode item : body.path("installments")) {
			Long number = number(item, "installmentNumber");
			installments.add(new Installment(text(item, "globalID"), number == null ? null : number.intValue(),
					text(item, "status"), number(item, "value")));
		}
		return installments;
	}

	@Override
	public void changeValue(String subscriptionId, long valueCents) {
		call("PUT /subscriptions/value", subscriptionId, http -> http.put()
				.uri("/subscriptions/{id}/value", subscriptionId).contentType(MediaType.APPLICATION_JSON)
				.body(Map.of("value", valueCents)).retrieve().body(JsonNode.class));
	}

	@Override
	public void cancelSubscription(String subscriptionId) {
		call("PUT /subscriptions/cancel", subscriptionId, http -> http.put()
				.uri("/subscriptions/{id}/cancel", subscriptionId).retrieve().body(JsonNode.class));
	}

	private static Map<String, Object> customer(Order order) {
		Map<String, Object> customer = new LinkedHashMap<>();
		customer.put("name", order.getBuyerName());
		customer.put("email", order.getBuyerEmail());
		if (order.getBuyerCpf() != null) {
			customer.put("taxID", order.getBuyerCpf());
		}
		if (order.getBuyerPhone() != null) {
			customer.put("phone", order.getBuyerPhone());
		}
		return customer;
	}

	/** No log vao a rota, o id e o motivo da recusa; nunca o AppID nem os dados da pessoa. */
	private JsonNode call(String name, String id, Function<RestClient, JsonNode> request) {
		if (properties.mode() == WooviProperties.Mode.NAO_CONFIGURADO) {
			LOGGER.error("[woovi] {} nao enviado: WOOVI_APP_ID esta vazio", name);
			throw new WooviException("WOOVI_APP_ID nao configurado");
		}
		long started = System.nanoTime();
		try {
			JsonNode body = request.apply(client);
			LOGGER.info("[woovi] {} {} ok em {} ms", name, id, elapsed(started));
			if (body == null) {
				throw new WooviException("resposta vazia");
			}
			return body;
		}
		catch (RestClientResponseException refused) {
			String reason = "status " + refused.getStatusCode().value() + ": " + reason(refused);
			LOGGER.error("[woovi] {} {} recusado em {} ms - {}", name, id, elapsed(started), reason);
			throw new WooviException(reason);
		}
		catch (RestClientException unreachable) {
			LOGGER.error("[woovi] {} {} sem resposta em {} ms - {}", name, id, elapsed(started),
					unreachable.getClass().getSimpleName());
			throw new WooviException("sem resposta da Woovi");
		}
	}

	private static String reason(RestClientResponseException refused) {
		String body = refused.getResponseBodyAsString();
		try {
			JsonNode error = refused.getResponseBodyAs(JsonNode.class);
			if (error != null && error.hasNonNull("error")) {
				body = error.get("error").toString();
			}
		}
		catch (RuntimeException notJson) {
			// fica o corpo como veio
		}
		String clean = body.replaceAll("\\p{Cntrl}+", " ");
		return clean.length() > 300 ? clean.substring(0, 300) : clean;
	}

	private static long elapsed(long started) {
		return (System.nanoTime() - started) / 1_000_000;
	}

	static String text(JsonNode node, String field) {
		JsonNode value = node.path(field);
		return value.isValueNode() && !value.isNull() && !value.asString().isBlank() ? value.asString() : null;
	}

	static Long number(JsonNode node, String field) {
		JsonNode value = node.path(field);
		return value.isIntegralNumber() ? Long.valueOf(value.asLong()) : null;
	}

	static Instant instant(String value) {
		try {
			return value == null ? null : Instant.parse(value);
		}
		catch (DateTimeParseException unknownFormat) {
			return null;
		}
	}
}
