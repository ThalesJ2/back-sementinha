package online.sementinha.backend;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** O sistema inteiro por HTTP: PostgreSQL de verdade e uma Woovi de mentira. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ApiTest {

	private static final FakeWoovi WOOVI = new FakeWoovi();
	private static final EmbeddedPostgres POSTGRES = start();
	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final String PHONE = "Mozilla/5.0 (iPhone; CPU iPhone OS 19_0 like Mac OS X) Mobile/15E148 Safari";
	private static final String PASSWORD = "uma-senha-bem-longa";
	private static int nextIp;

	@LocalServerPort
	private int port;
	@Autowired
	private JdbcTemplate jdbc;
	@Autowired
	private online.sementinha.backend.woovi.Reconciliation reconciliation;
	@Autowired
	private online.sementinha.backend.downloads.ProductFiles productFiles;
	@Autowired
	private online.sementinha.backend.downloads.DownloadProperties downloadProperties;
	@Autowired
	private javax.crypto.SecretKey jwtKey;
	private final HttpClient http = HttpClient.newHttpClient();
	/** Cada teste chega de um IP, para os limites de um nao pesarem no outro. */
	private String ip;
	private String userAgent = PHONE;

	private static EmbeddedPostgres start() {
		try {
			return EmbeddedPostgres.start();
		}
		catch (Exception failure) {
			throw new IllegalStateException(failure);
		}
	}

	@DynamicPropertySource
	static void properties(DynamicPropertyRegistry registry) {
		registry.add("spring.config.import", () -> "");
		registry.add("DATABASE_URL", () -> POSTGRES.getJdbcUrl("postgres", "postgres"));
		registry.add("DATABASE_USERNAME", () -> "postgres");
		registry.add("DATABASE_PASSWORD", () -> "postgres");
		registry.add("JWT_SECRET", () -> "segredo-de-teste-com-mais-de-32-caracteres");
		registry.add("ADMIN_EMAIL", () -> "Admin@Teste.com");
		registry.add("ADMIN_PASSWORD", () -> PASSWORD);
		registry.add("CORS_ALLOWED_ORIGINS", () -> "https://sementinha.online");
		registry.add("WOOVI_BASE_URL", WOOVI::url);
		registry.add("WOOVI_APP_ID", () -> "app-id-de-teste");
		registry.add("WOOVI_SIMULATED", () -> "false");
		registry.add("DOWNLOAD_DAILY_LIMIT", () -> "3");
		registry.add("sementinha.downloads.max-size", () -> "3MB");
		registry.add("DRAWINGS_DAILY_DOWNLOADS", () -> "6");
		registry.add("GOOGLE_CLIENT_IDS", () -> "site-id, app-id");
		registry.add("sementinha.google.keys-url", () -> WOOVI.url() + "/google-keys");
		registry.add("WOOVI_WEBHOOK_PUBLIC_KEY", WOOVI::publicKey);
		registry.add("sementinha.reconciliation.delay", () -> "1h");
	}

	@BeforeEach
	void reset() {
		WOOVI.refusing = false;
		ip = "203.0.113." + ++nextIp;
	}

	record Reply(int status, String body, HttpResponse<String> raw) {

		JsonNode json() {
			return JSON.readTree(body);
		}
	}

	private Reply send(String method, String path, String body, String... headers) throws Exception {
		HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
				.header("User-Agent", userAgent)
				.header("X-Forwarded-For", ip)
				.method(method, body == null ? HttpRequest.BodyPublishers.noBody()
						: HttpRequest.BodyPublishers.ofString(body));
		if (body != null) {
			request.header("Content-Type", "application/json");
		}
		if (headers.length > 0) {
			request.headers(headers);
		}
		HttpResponse<String> response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
		return new Reply(response.statusCode(), response.body(), response);
	}

	private String login() throws Exception {
		Reply reply = send("POST", "/api/v1/auth/login",
				"{\"email\":\"admin@teste.com\",\"password\":\"" + PASSWORD + "\"}", "X-Forwarded-For", ip);
		assertThat(reply.status()).isEqualTo(200);
		return "Bearer " + reply.json().get("accessToken").asString();
	}

	private Reply admin(String method, String path, String body) throws Exception {
		return send(method, "/api/v1/admin" + path, body, "Authorization", token());
	}

	private static String token;

	private String token() throws Exception {
		if (token == null) {
			token = login();
		}
		return token;
	}

	private Reply webhook(String body) throws Exception {
		return send("POST", "/api/v1/webhooks/woovi", body, "x-webhook-signature", WOOVI.sign(body));
	}

	private static String purchase(String email) {
		return purchase(email, null);
	}

	private static String purchase(String email, UUID visitor) {
		return """
				{"productSlug":"sementinha-completa","buyer":{"name":"Maria Souza","email":"%s","cpf":"529.982.247-25"},"visitorId":%s}"""
				.formatted(email, visitor == null ? null : "\"" + visitor + "\"");
	}

	private static String charged(String event, String orderId, long value) {
		return """
				{"event":"%s","charge":{"globalID":"cobranca-%s","correlationID":"%s","status":"COMPLETED","value":%d,"customer":{"name":"Maria Souza","email":"segredo@teste.com"}},"pix":{"payer":{"name":"Maria"}}}"""
				.formatted(event, orderId, orderId, value);
	}

	private JsonNode buy(String email) throws Exception {
		Reply reply = send("POST", "/api/v1/public/checkout", purchase(email));
		assertThat(reply.status()).as(reply.body()).isEqualTo(201);
		return reply.json();
	}

	private JsonNode order(String id) throws Exception {
		return send("GET", "/api/v1/public/orders/" + id, null).json();
	}

	private int payments(String orderId) {
		return jdbc.queryForObject("select count(*) from payments where order_id = ?", Integer.class,
				UUID.fromString(orderId));
	}

	// ------------------------------------------------------------------ publico

	@Test
	void mostraOPrecoSemLogin() throws Exception {
		Reply reply = send("GET", "/api/v1/public/products/sementinha-completa", null, "Origin",
				"https://sementinha.online");
		assertThat(reply.json().get("price").asString()).isEqualTo("R$ 19,90");
		assertThat(reply.raw().headers().firstValue("Access-Control-Allow-Origin")).hasValue("https://sementinha.online");
		assertThat(send("GET", "/api/v1/public/products/nao-existe", null).status()).isEqualTo(404);
		assertThat(send("GET", "/api/v1/public/products", null, "Origin", "https://outro.site").status()).isEqualTo(403);
	}

	@Test
	void compraAvulsaDoPixAoAcesso() throws Exception {
		JsonNode order = buy("avulsa@teste.com");
		String id = order.get("id").asString();
		assertThat(order.get("status").asString()).isEqualTo("PENDENTE");
		assertThat(order.get("pix").get("copyPaste").asString()).startsWith("000201PIX");
		assertThat(order.get("access").get("granted").asBoolean()).isFalse();
		assertThat(send("GET", order.get("pix").get("qrCodePath").asString(), null).body()).startsWith("<svg");
		FakeWoovi.Call call = WOOVI.calls.stream().filter(c -> c.body().path("correlationID").asString("").equals(id))
				.findFirst().orElseThrow();
		assertThat(call.authorization()).isEqualTo("app-id-de-teste");
		assertThat(call.body().get("value").asLong()).isEqualTo(1990);

		String paid = charged("OPENPIX:CHARGE_COMPLETED", id, 1990);
		assertThat(send("POST", "/api/v1/webhooks/woovi", paid).status()).isEqualTo(401);
		assertThat(send("POST", "/api/v1/webhooks/woovi", paid, "x-webhook-signature", WOOVI.sign("outro")).status())
				.isEqualTo(401);
		assertThat(order(id).get("status").asString()).isEqualTo("PENDENTE");

		assertThat(webhook(paid).status()).isEqualTo(200);
		assertThat(webhook(paid).status()).isEqualTo(200);
		assertThat(webhook(charged("OPENPIX:CHARGE_COMPLETED_NOT_SAME_CUSTOMER_PAYER", id, 1990)).status()).isEqualTo(200);
		assertThat(webhook(charged("OPENPIX:CHARGE_EXPIRED", id, 1990)).status()).isEqualTo(200);
		JsonNode after = order(id);
		assertThat(after.get("status").asString()).isEqualTo("PAGO");
		assertThat(after.get("access").get("granted").asBoolean()).isTrue();
		assertThat(after.get("access").get("validUntil").isNull()).isTrue();
		assertThat(after.toString()).doesNotContain("Maria", "avulsa@teste.com", "52998224725");
		assertThat(payments(id)).isEqualTo(1);
		assertThat(jdbc.queryForList("select payload from webhook_events where correlation_id = ?", String.class, id))
				.isNotEmpty().allSatisfy(payload -> assertThat(payload).doesNotContain("Maria", "segredo@teste.com"));
	}

	@Test
	void avisoRepetidoAoMesmoTempoEntraUmaVez() throws Exception {
		String id = buy("simultaneo@teste.com").get("id").asString();
		String paid = charged("OPENPIX:CHARGE_COMPLETED", id, 1990);
		List<Reply> replies = together(8, () -> webhook(paid));
		assertThat(replies).allSatisfy(reply -> assertThat(reply.status()).isEqualTo(200));
		assertThat(payments(id)).isEqualTo(1);
	}

	@Test
	void pagamentoMenorNaoLibera() throws Exception {
		String id = buy("menor@teste.com").get("id").asString();
		assertThat(webhook(charged("OPENPIX:CHARGE_COMPLETED", id, 100)).status()).isEqualTo(200);
		assertThat(order(id).get("status").asString()).isEqualTo("PENDENTE");
		assertThat(jdbc.queryForObject("select outcome from webhook_events where correlation_id = ?", String.class, id))
				.isEqualTo("REJEITADO");
	}

	@Test
	void cliqueDuploGeraUmPedidoSo() throws Exception {
		String key = UUID.randomUUID().toString();
		List<Reply> replies = together(6, () -> send("POST", "/api/v1/public/checkout", purchase("duplo@teste.com"),
				"Idempotency-Key", key));
		assertThat(replies).allSatisfy(reply -> assertThat(reply.status()).as(reply.body()).isEqualTo(201));
		assertThat(replies.stream().map(reply -> reply.json().get("id").asString()).distinct()).hasSize(1);
		assertThat(WOOVI.count("POST /api/v1/charge", replies.getFirst().json().get("id").asString())).isEqualTo(1);
		assertThat(send("POST", "/api/v1/public/checkout", purchase("outra@teste.com"), "Idempotency-Key", key).status())
				.isEqualTo(409);
	}

	@Test
	void wooviForaDoArNaoVazaOMotivo() throws Exception {
		WOOVI.refusing = true;
		Reply reply = send("POST", "/api/v1/public/checkout", purchase("falha@teste.com"));
		assertThat(reply.status()).isEqualTo(502);
		assertThat(reply.json().get("code").asString()).isEqualTo("PAGAMENTO_INDISPONIVEL");
		assertThat(reply.body()).doesNotContain("segredo-interno");
		assertThat(jdbc.queryForObject("select status from orders where buyer_email = 'falha@teste.com'", String.class))
				.isEqualTo("FALHOU");
	}

	@Test
	void vendaEntraMesmoSemOAviso() throws Exception {
		String id = buy("semaviso@teste.com").get("id").asString();
		WOOVI.answers.put("GET /api/v1/charge/" + id,
				"{\"charge\":{\"status\":\"COMPLETED\",\"value\":1990,\"paidAt\":\"2026-12-23T12:00:00.000Z\"}}");
		assertThat(admin("POST", "/orders/" + id + "/sync", null).json().get("order").get("status").asString())
				.isEqualTo("PAGO");
		assertThat(webhook(charged("OPENPIX:CHARGE_COMPLETED", id, 1990)).status()).isEqualTo(200);
		assertThat(payments(id)).isEqualTo(1);
	}

	@Test
	void assinaturaDaAprovacaoAoCancelamento() throws Exception {
		Reply created = admin("POST", "/products", """
				{"slug":"clube","name":"Clube","billingType":"ASSINATURA","frequency":"MENSAL","priceCents":1490,"accessKey":"completa","status":"ATIVO"}""");
		assertThat(created.status()).as(created.body()).isEqualTo(201);
		String buyer = "\"name\":\"Ana Lima\",\"email\":\"ana@teste.com\"";
		assertThat(send("POST", "/api/v1/public/checkout", "{\"productSlug\":\"clube\",\"buyer\":{" + buyer + "}}").status())
				.isEqualTo(400);
		Reply reply = send("POST", "/api/v1/public/checkout", "{\"productSlug\":\"clube\",\"buyer\":{" + buyer + """
				,"cpf":"52998224725","phone":"(11) 98888-7777","address":{"zipcode":"04556-300","street":"Rua A","number":"1",
				"neighborhood":"Centro","city":"São Paulo","state":"sp"}}}""");
		assertThat(reply.status()).as(reply.body()).isEqualTo(201);
		String id = reply.json().get("id").asString();
		assertThat(reply.json().get("pix").get("copyPaste").asString()).startsWith("000201AUTO");
		JsonNode sent = WOOVI.calls.stream().filter(c -> c.route().equals("POST /api/v1/subscriptions")).findFirst()
				.orElseThrow().body();
		assertThat(sent.get("type").asString()).isEqualTo("PIX_RECURRING");
		assertThat(sent.get("frequency").asString()).isEqualTo("MONTHLY");
		assertThat(sent.get("customer").get("phone").asString()).isEqualTo("5511988887777");

		String subscription = "assinatura-" + id;
		assertThat(webhook("{\"event\":\"PIX_AUTOMATIC_APPROVED\",\"globalID\":\"" + subscription + "\"}").status()).isEqualTo(200);
		assertThat(order(id).get("status").asString()).isEqualTo("PENDENTE");
		webhook(installment(subscription, 1));
		webhook(installment(subscription, 1));
		JsonNode paid = order(id);
		assertThat(paid.get("status").asString()).isEqualTo("PAGO");
		assertThat(paid.get("access").get("granted").asBoolean()).isTrue();
		Instant firstEnd = periodEnd(id);
		assertThat(firstEnd).isBetween(Instant.now().plus(27, ChronoUnit.DAYS), Instant.now().plus(32, ChronoUnit.DAYS));
		webhook(installment(subscription, 2));
		assertThat(periodEnd(id)).isAfter(firstEnd.plus(27, ChronoUnit.DAYS));
		assertThat(payments(id)).isEqualTo(2);

		JsonNode item = admin("GET", "/subscriptions?status=ATIVA", null).json().get("items").get(0);
		assertThat(admin("GET", "/dashboard", null).json().get("subscriptions").get("monthlyRevenueCents").asLong())
				.isEqualTo(1490);
		String subscriptionId = item.get("id").asString();
		WOOVI.refusing = true;
		assertThat(admin("POST", "/subscriptions/" + subscriptionId + "/cancel", null).status()).isEqualTo(502);
		WOOVI.refusing = false;
		assertThat(admin("GET", "/subscriptions?status=ATIVA", null).json().get("total").asLong()).isEqualTo(1);
		assertThat(admin("POST", "/subscriptions/" + subscriptionId + "/cancel", null).json().get("status").asString())
				.isEqualTo("CANCELADA");
		assertThat(WOOVI.calls).anyMatch(c -> c.route().equals("PUT /api/v1/subscriptions/" + subscription + "/cancel"));
		// Cancelou, mas ja pagou: usa ate o fim do periodo, e nem um dia a mais.
		assertThat(order(id).get("access").get("granted").asBoolean()).isTrue();
		jdbc.update("update subscriptions set current_period_end = now() - interval '1 minute' where order_id = ?", UUID.fromString(id));
		assertThat(order(id).get("access").get("granted").asBoolean()).isFalse();
	}

	@Test
	void assinaturaConfereNaWooviERecusaNoBanco() throws Exception {
		admin("POST", "/products", """
				{"slug":"anual","name":"Anual","billingType":"ASSINATURA","frequency":"ANUAL","priceCents":1490,"accessKey":"completa","status":"ATIVO"}""");
		String body = """
				{"productSlug":"anual","buyer":{"name":"Rui","email":"%s","cpf":"52998224725","phone":"11988887777","address":{"zipcode":"04556300","street":"Rua A","number":"1","neighborhood":"Centro","city":"São Paulo","state":"SP"}}}""";
		String lost = send("POST", "/api/v1/public/checkout", body.formatted("perdido@teste.com")).json().get("id").asString();
		WOOVI.answers.put("GET /api/v1/subscriptions/assinatura-" + lost + "/installments", """
				{"installments":[{"globalID":"a","installmentNumber":1,"value":1490,"status":"COMPLETED"},{"globalID":"b","installmentNumber":2,"value":1490,"status":"ACTIVE"}]}""");
		reconciliation.check(UUID.fromString(lost));
		reconciliation.check(UUID.fromString(lost));
		assertThat(order(lost).get("status").asString()).isEqualTo("PAGO");
		assertThat(payments(lost)).isEqualTo(1);
		assertThat(periodEnd(lost)).isAfter(Instant.now().plus(360, ChronoUnit.DAYS));

		// Venceu ha muito tempo e nenhuma parcela nova entrou: fica em atraso e perde o acesso.
		jdbc.update("update subscriptions set current_period_end = now() - interval '9 days' where order_id = ?", UUID.fromString(lost));
		reconciliation.check(UUID.fromString(lost));
		assertThat(jdbc.queryForObject("select status from subscriptions where order_id = ?", String.class, UUID.fromString(lost)))
				.isEqualTo("INADIMPLENTE");
		assertThat(order(lost).get("access").get("granted").asBoolean()).isFalse();
		jdbc.update("update subscriptions set status = 'CANCELADA' where order_id = ?", UUID.fromString(lost));

		String refused = send("POST", "/api/v1/public/checkout", body.formatted("recusou@teste.com")).json().get("id").asString();
		webhook("{\"event\":\"PIX_AUTOMATIC_REJECTED\",\"globalID\":\"assinatura-" + refused + "\"}");
		assertThat(order(refused).get("status").asString()).isEqualTo("CANCELADO");
	}

	@Test
	void pedidoNaoPagoExpiraMasDinheiroAtrasadoValeAVenda() throws Exception {
		String id = buy("atrasado@teste.com").get("id").asString();
		WOOVI.answers.put("GET /api/v1/charge/" + id, "{\"charge\":{\"status\":\"EXPIRED\",\"value\":1990}}");
		reconciliation.check(UUID.fromString(id));
		assertThat(order(id).get("status").asString()).isEqualTo("EXPIRADO");
		webhook(charged("OPENPIX:CHARGE_COMPLETED", id, 1990));
		assertThat(order(id).get("status").asString()).isEqualTo("PAGO");
	}

	@Test
	void simuladoNaoLigaJuntoComAWooviDeVerdade() {
		org.assertj.core.api.Assertions.assertThatThrownBy(() -> new online.sementinha.backend.woovi.WooviProperties(
				"https://api.openpix.com.br", "app-id", true, "chave")).isInstanceOf(IllegalStateException.class);
	}

	private Instant periodEnd(String orderId) {
		return jdbc.queryForObject("select current_period_end from subscriptions where order_id = ?",
				java.sql.Timestamp.class, UUID.fromString(orderId)).toInstant();
	}

	private static String installment(String subscription, int number) {
		return """
				{"event":"PIX_AUTOMATIC_COBR_COMPLETED","installmentNumber":%d,"value":1490,"status":"COMPLETED","correlationID":"p-%d","paymentSubscriptionGlobalID":"%s","globalID":"parcela-%s-%d"}"""
				.formatted(number, number, subscription, subscription, number);
	}

	@Test
	void recuperaACompraSoComOsDadosCertos() throws Exception {
		JsonNode order = buy("recupera@teste.com");
		webhook(charged("OPENPIX:CHARGE_COMPLETED", order.get("id").asString(), 1990));
		assertThat(restore("Recupera@teste.com", "529.982.247-25")).hasSize(1);
		assertThat(restore("recupera@teste.com", order.get("code").asString().toLowerCase())).hasSize(1);
		assertThat(restore("recupera@teste.com", "111.444.777-35")).isEmpty();
		assertThat(restore("outra@teste.com", "529.982.247-25")).isEmpty();
	}

	private JsonNode restore(String email, String document) throws Exception {
		return send("POST", "/api/v1/public/purchases/restore",
				"{\"email\":\"" + email + "\",\"document\":\"" + document + "\"}").json();
	}

	@Test
	void recusaDadosErrados() throws Exception {
		assertThat(send("POST", "/api/v1/public/checkout", purchase("nao-e-email")).status()).isEqualTo(400);
		assertThat(send("POST", "/api/v1/public/checkout", purchase("a@b.com").replace("529.982.247-25", "111.111.111-11"))
				.status()).isEqualTo(400);
		assertThat(send("POST", "/api/v1/public/checkout", "{quebrado").status()).isEqualTo(400);
		assertThat(send("GET", "/api/v1/public/orders/123", null).status()).isEqualTo(400);
	}

	@Test
	void limitaTentativasPorIp() throws Exception {
		List<Integer> statuses = new ArrayList<>();
		for (int i = 0; i < 12; i++) {
			statuses.add(send("POST", "/api/v1/auth/login", "{\"email\":\"x" + i + "@teste.com\",\"password\":\"errada\"}").status());
		}
		assertThat(statuses.subList(0, 10)).containsOnly(401);
		assertThat(statuses.subList(10, 12)).containsOnly(429);
	}

	// ------------------------------------------------------------------ visitas

	@Test
	void sabeQuemEntrouEDeOndeVeioAVenda() throws Exception {
		UUID visitor = UUID.randomUUID();
		long before = admin("GET", "/online", null).json().get("visitors").asLong();
		long opened = admin("GET", "/dashboard", null).json().get("funnel").get("openedCheckout").asLong();
		event(visitor, "PAGINA_VISTA", "\"utmSource\":\"TikTok\",\"utmCampaign\":\"natal\",\"path\":\"/?email=segredo\"");
		event(visitor, "PRODUTO_VISTO", "\"productSlug\":\"sementinha-completa\"");
		event(visitor, "CHECKOUT_ABERTO", "\"productSlug\":\"sementinha-completa\"");
		event(visitor, "SINAL_DE_VIDA", "\"path\":\"/\"");
		assertThat(jdbc.queryForObject("select count(*) from site_sessions where visitor_id = ?", Integer.class, visitor))
				.isEqualTo(1);
		assertThat(jdbc.queryForList("select path from site_events where visitor_id = ? and path is not null", String.class, visitor))
				.containsOnly("/");
		assertThat(admin("GET", "/online", null).json().get("visitors").asLong()).isEqualTo(before + 1);

		userAgent = "WhatsApp/2.24";
		event(UUID.randomUUID(), "PAGINA_VISTA", "\"path\":\"/\"");
		userAgent = PHONE;
		assertThat(admin("GET", "/online", null).json().get("visitors").asLong()).isEqualTo(before + 1);

		Reply reply = send("POST", "/api/v1/public/checkout", purchase("tiktok@teste.com", visitor));
		webhook(charged("OPENPIX:CHARGE_COMPLETED", reply.json().get("id").asString(), 1990));
		JsonNode dashboard = admin("GET", "/dashboard", null).json();
		assertThat(dashboard.get("days")).hasSize(30);
		assertThat(dashboard.get("totals").get("revenueCents").asLong()).isGreaterThanOrEqualTo(1990);
		assertThat(dashboard.get("sources")).anySatisfy(source -> {
			assertThat(source.get("source").asString()).isEqualTo("tiktok");
			assertThat(source.get("sales").asLong()).isEqualTo(1);
			assertThat(source.get("visitors").asLong()).isEqualTo(1);
		});
		assertThat(dashboard.get("funnel").get("openedCheckout").asLong()).isEqualTo(opened + 1);
	}

	@Test
	void mostraQualCampanhaEVideoTrouxeAVenda() throws Exception {
		UUID visitor = UUID.randomUUID();
		String first = "\"utmSource\":\"ig\",\"utmMedium\":\"Perfil\",\"utmCampaign\":\"serie\",\"utmContent\":\"ep1\"";
		String second = "\"utmSource\":\"instagram\",\"utmMedium\":\"ads\",\"utmCampaign\":\"serie\",\"utmContent\":\"ep2\",\"utmTerm\":\"colorir\"";
		event(visitor, "PAGINA_VISTA", first);
		event(visitor, "PAGINA_VISTA", first);
		event(visitor, "PAGINA_VISTA", "\"path\":\"/outra\"");
		assertThat(sessions(visitor)).isEqualTo(1);
		// Outro video da mesma rede, minutos depois: e outra visita.
		event(visitor, "PAGINA_VISTA", second);
		event(visitor, "CHECKOUT_ABERTO", "\"productSlug\":\"sementinha-completa\"");
		assertThat(sessions(visitor)).isEqualTo(2);
		event(UUID.randomUUID(), "PAGINA_VISTA", "\"utmSource\":\"instagram\",\"utmMedium\":\"perfil\"");

		String id = send("POST", "/api/v1/public/checkout", purchase("serie@teste.com", visitor)).json().get("id").asString();
		webhook(charged("OPENPIX:CHARGE_COMPLETED", id, 1990));
		JsonNode order = admin("GET", "/orders/" + id, null).json();
		assertThat(order.get("content").asString()).isEqualTo("ep2");
		assertThat(order.get("term").asString()).isEqualTo("colorir");
		assertThat(order.get("channel").asString()).isEqualTo("REDE_SOCIAL_PAGA");

		JsonNode videos = admin("GET", "/acquisition?groupBy=ORIGEM,CAMPANHA,CONTEUDO", null).json().get("rows");
		assertThat(row(videos, "CONTEUDO", "ep1")).isEqualTo("instagram serie 1 0 0 0 0.0");
		assertThat(row(videos, "CONTEUDO", "ep2")).isEqualTo("instagram serie 1 1 1 1990 100.0");
		JsonNode campaigns = admin("GET", "/acquisition", null).json().get("rows");
		assertThat(row(campaigns, "CAMPANHA", "serie")).isEqualTo("instagram serie 1 1 1 1990 100.0");
		assertThat(campaigns).anySatisfy(found -> {
			assertThat(found.get("group").get("ORIGEM").asString()).isEqualTo("instagram");
			assertThat(found.get("group").get("CAMPANHA").isNull()).isTrue();
		});
		assertThat(admin("GET", "/acquisition?groupBy=CANAL", null).json().get("rows")).anySatisfy(found ->
				assertThat(found.get("group").get("CANAL").asString()).isEqualTo("REDE_SOCIAL_PAGA"));
		assertThat(admin("GET", "/acquisition?groupBy=buyer_email", null).status()).isEqualTo(400);
		assertThat(admin("GET", "/acquisition?from=2020-01-01", null).status()).isEqualTo(400);
	}

	private Integer sessions(UUID visitor) {
		return jdbc.queryForObject("select count(*) from site_sessions where visitor_id = ?", Integer.class, visitor);
	}

	private static String row(JsonNode rows, String dimension, String value) {
		for (JsonNode row : rows) {
			JsonNode group = row.get("group");
			if (value.equals(group.get(dimension).asString(null))) {
				return "%s %s %s %s %s %s %s".formatted(group.get("ORIGEM").asString(), group.get("CAMPANHA").asString(), row.get("visitors"),
						row.get("openedCheckout"), row.get("sales"), row.get("revenueCents"), row.get("conversionPercent"));
			}
		}
		return "sem linha";
	}

	private void event(UUID visitor, String type, String fields) throws Exception {
		assertThat(send("POST", "/api/v1/public/events",
				"{\"visitorId\":\"" + visitor + "\",\"type\":\"" + type + "\"," + fields + "}").status()).isEqualTo(204);
	}

	// ------------------------------------------------------------------ painel

	@Test
	void painelExigeLoginESairDerrubaASessao() throws Exception {
		for (String path : List.of("/dashboard", "/orders", "/orders/export.csv", "/subscriptions", "/products", "/coupons", "/drawings", "/admins",
				"/online", "/acquisition", "/woovi/status", "/woovi/events")) {
			assertThat(send("GET", "/api/v1/admin" + path, null).status()).as(path).isEqualTo(401);
			assertThat(admin("GET", path, null).status()).as(path).isEqualTo(200);
		}
		assertThat(send("POST", "/api/v1/dev/orders/" + UUID.randomUUID() + "/pay", null).status()).isEqualTo(404);
		String session = login();
		assertThat(send("GET", "/api/v1/auth/me", null, "Authorization", session).status()).isEqualTo(200);
		assertThat(send("POST", "/api/v1/auth/logout", null, "Authorization", session).status()).isEqualTo(204);
		assertThat(send("GET", "/api/v1/auth/me", null, "Authorization", session).status()).isEqualTo(401);
		token = null;
	}

	@Test
	void naoDesligaOUltimoAdmin() throws Exception {
		String me = send("GET", "/api/v1/auth/me", null, "Authorization", token()).json().get("id").asString();
		assertThat(admin("PATCH", "/admins/" + me, "{\"active\":false}").status()).isEqualTo(409);
		assertThat(admin("POST", "/admins", "{\"name\":\"B\",\"email\":\"b@teste.com\",\"password\":\"curta\"}").status()).isEqualTo(400);
	}

	@Test
	void planilhaNaoExecutaFormula() throws Exception {
		send("POST", "/api/v1/public/checkout", purchase("formula@teste.com").replace("Maria Souza", "=HYPERLINK(1);x"));
		assertThat(admin("GET", "/orders/export.csv?q=formula@teste.com", null).body()).contains("\"'=HYPERLINK(1);x\"");
		assertThat(admin("GET", "/orders?q=%25", null).json().get("total").asLong()).isZero();
	}

	@Test
	void precoNovoNaoMudaPedidoAntigo() throws Exception {
		JsonNode product = admin("POST", "/products", """
				{"slug":"kit","name":"Kit","billingType":"AVULSO","priceCents":1000,"accessKey":"kit","status":"ATIVO"}""").json();
		String id = send("POST", "/api/v1/public/checkout", purchase("kit@teste.com").replace("sementinha-completa", "kit")).json().get("id").asString();
		assertThat(admin("PUT", "/products/" + product.get("id").asString(), """
				{"slug":"kit","name":"Kit","billingType":"AVULSO","priceCents":2000,"accessKey":"kit","status":"INATIVO"}""").status()).isEqualTo(200);
		assertThat(order(id).get("amountCents").asLong()).isEqualTo(1000);
		assertThat(send("GET", "/api/v1/public/products/kit", null).status()).isEqualTo(404);
		assertThat(admin("POST", "/products", """
				{"slug":"x","name":"X","billingType":"ASSINATURA","priceCents":1000,"accessKey":"x","status":"ATIVO"}""").status()).isEqualTo(400);
	}

	// ------------------------------------------------------- cupons e planos

	private String product(String fields) throws Exception {
		Reply reply = admin("POST", "/products", "{\"accessKey\":\"completa\",\"status\":\"ATIVO\"," + fields + "}");
		assertThat(reply.status()).as(reply.body()).isEqualTo(201);
		return reply.json().get("id").asString();
	}

	private String coupon(String fields) throws Exception {
		Reply reply = admin("POST", "/coupons", "{\"status\":\"ATIVO\",\"appliesTo\":\"PRIMEIRA_COBRANCA\"," + fields + "}");
		assertThat(reply.status()).as(reply.body()).isEqualTo(201);
		return reply.json().get("id").asString();
	}

	private Reply buyWith(String slug, String email, String extra, String... headers) throws Exception {
		return send("POST", "/api/v1/public/checkout", """
				{"productSlug":"%s",%s"buyer":{"name":"Ana Lima","email":"%s","cpf":"52998224725","phone":"11988887777","address":{"zipcode":"04556300","street":"Rua A","number":"1","neighborhood":"Centro","city":"São Paulo","state":"SP"}}}"""
				.formatted(slug, extra, email), headers);
	}

	private Reply check(String coupon, String slug) throws Exception {
		return send("POST", "/api/v1/public/coupons/check", "{\"couponCode\":\"" + coupon + "\",\"productSlug\":\"" + slug + "\"}");
	}

	private JsonNode sentToWoovi(String route, String orderId) {
		return WOOVI.calls.stream().filter(c -> c.route().equals(route)
				&& c.body().path("correlationID").asString("").equals(orderId)).findFirst().orElseThrow().body();
	}

	@Test
	void cupomBaixaOPrecoCobradoEContaOUso() throws Exception {
		coupon("\"code\":\"natal10\",\"discountType\":\"PERCENTUAL\",\"discountValue\":10,\"oncePerCustomer\":true");
		JsonNode seen = check(" Natal10 ", "sementinha-completa").json();
		assertThat(seen.get("amount").asString()).isEqualTo("R$ 17,91");
		assertThat(seen.get("discountCents").asLong()).isEqualTo(199);
		assertThat(seen.get("renewalCents").isNull()).isTrue();

		JsonNode order = buyWith("sementinha-completa", "cupom@teste.com", "\"couponCode\":\"natal10\",").json();
		String id = order.get("id").asString();
		assertThat(order.get("listPriceCents").asLong()).isEqualTo(1990);
		assertThat(order.get("amountCents").asLong()).isEqualTo(1791);
		assertThat(sentToWoovi("POST /api/v1/charge", id).get("value").asLong()).isEqualTo(1791);
		webhook(charged("OPENPIX:CHARGE_COMPLETED", id, 1791));
		assertThat(order(id).get("status").asString()).isEqualTo("PAGO");

		Reply again = buyWith("sementinha-completa", "Cupom@teste.com", "\"couponCode\":\"NATAL10\",");
		assertThat(again.status()).isEqualTo(400);
		assertThat(again.json().get("code").asString()).isEqualTo("CUPOM_INVALIDO");
		assertThat(admin("GET", "/coupons", null).json()).anySatisfy(coupon -> {
			assertThat(coupon.get("code").asString()).isEqualTo("NATAL10");
			assertThat(coupon.get("uses").asLong()).isEqualTo(1);
			assertThat(coupon.get("revenueCents").asLong()).isEqualTo(1791);
		});
		assertThat(admin("GET", "/orders/export.csv?q=cupom@teste.com", null).body()).contains("\"NATAL10\";1,99");
	}

	@Test
	void cupomRecusaForaDaRegra() throws Exception {
		String kit = product("\"slug\":\"kit-cupom\",\"name\":\"Kit\",\"billingType\":\"AVULSO\",\"priceCents\":1000");
		coupon("\"code\":\"SOKIT\",\"discountType\":\"VALOR\",\"discountValue\":99999,\"productIds\":[\"" + kit + "\"]");
		coupon("\"code\":\"VENCIDO\",\"discountType\":\"VALOR\",\"discountValue\":100,\"endsOn\":\"2020-01-01\"");
		coupon("\"code\":\"FUTURO\",\"discountType\":\"VALOR\",\"discountValue\":100,\"startsOn\":\"2099-01-01\"");
		assertThat(check("SOKIT", "kit-cupom").json().get("amountCents").asLong()).isEqualTo(100);
		for (String code : List.of("SOKIT", "VENCIDO", "FUTURO", "NAOEXISTE", "BEMVINDO10")) {
			assertThat(check(code, "sementinha-completa").json().get("code").asString()).as(code).isEqualTo("CUPOM_INVALIDO");
		}
		assertThat(admin("POST", "/coupons", """
				{"code":"CEM","status":"ATIVO","appliesTo":"PRIMEIRA_COBRANCA","discountType":"PERCENTUAL","discountValue":100}""").status()).isEqualTo(400);
		assertThat(admin("POST", "/coupons", """
				{"code":"sokit","status":"ATIVO","appliesTo":"PRIMEIRA_COBRANCA","discountType":"PERCENTUAL","discountValue":10}""").status()).isEqualTo(409);
	}

	@Test
	void ultimaUnidadeDoCupomSaiUmaVezSo() throws Exception {
		coupon("\"code\":\"ULTIMO\",\"discountType\":\"PERCENTUAL\",\"discountValue\":50,\"maxUses\":1");
		java.util.concurrent.atomic.AtomicInteger buyer = new java.util.concurrent.atomic.AtomicInteger();
		List<Reply> replies = together(6, () -> buyWith("sementinha-completa", "fila" + buyer.incrementAndGet() + "@teste.com",
				"\"couponCode\":\"ULTIMO\","));
		assertThat(replies.stream().filter(reply -> reply.status() == 201)).hasSize(1);
		assertThat(replies.stream().filter(reply -> reply.status() == 400)).hasSize(5);
		// O Pix venceu sem pagamento: a vaga volta.
		jdbc.update("update orders set status = 'EXPIRADO' where coupon_code = 'ULTIMO'");
		assertThat(buyWith("sementinha-completa", "sobrou@teste.com", "\"couponCode\":\"ULTIMO\",").status()).isEqualTo(201);
	}

	@Test
	void descontoSoNaPrimeiraVoltaAoPrecoCheio() throws Exception {
		product("\"slug\":\"mes-cupom\",\"name\":\"Mês\",\"billingType\":\"ASSINATURA\",\"frequency\":\"MENSAL\",\"priceCents\":1000");
		coupon("\"code\":\"PRIMEIRA\",\"discountType\":\"PERCENTUAL\",\"discountValue\":50");
		admin("POST", "/coupons", """
				{"code":"SEMPRE","status":"ATIVO","appliesTo":"TODAS_COBRANCAS","discountType":"PERCENTUAL","discountValue":50}""");
		String id = buyWith("mes-cupom", "primeira@teste.com", "\"couponCode\":\"PRIMEIRA\",").json().get("id").asString();
		JsonNode sent = sentToWoovi("POST /api/v1/subscriptions", id);
		assertThat(sent.get("value").asLong()).isEqualTo(500);
		assertThat(sent.get("pixRecurringOptions").get("minimumValue").asLong()).isEqualTo(1000);
		String always = buyWith("mes-cupom", "sempre@teste.com", "\"couponCode\":\"SEMPRE\",").json().get("id").asString();
		assertThat(sentToWoovi("POST /api/v1/subscriptions", always).get("pixRecurringOptions").get("minimumValue").asLong()).isEqualTo(500);

		String route = "PUT /api/v1/subscriptions/assinatura-" + id + "/value";
		reconciliation.restoreFullPrice();
		assertThat(WOOVI.calls).noneMatch(c -> c.route().equals(route));
		webhook(installment("assinatura-" + id, 1).replace("1490", "500"));
		webhook(installment("assinatura-" + always, 1).replace("1490", "500"));
		WOOVI.refusing = true;
		reconciliation.restoreFullPrice();
		WOOVI.refusing = false;
		reconciliation.restoreFullPrice();
		reconciliation.restoreFullPrice();
		List<FakeWoovi.Call> changes = WOOVI.calls.stream().filter(c -> c.route().equals(route)).toList();
		assertThat(changes).hasSize(2).allSatisfy(c -> assertThat(c.body().get("value").asLong()).isEqualTo(1000));
		assertThat(WOOVI.calls).noneMatch(c -> c.route().equals("PUT /api/v1/subscriptions/assinatura-" + always + "/value"));
		webhook(installment("assinatura-" + id, 2).replace("1490", "1000"));
		assertThat(payments(id)).isEqualTo(2);
		jdbc.update("update subscriptions set status = 'CANCELADA' where order_id in (?, ?)", UUID.fromString(id), UUID.fromString(always));
	}

	@Test
	void planoAnualNumPixSoNaoRenovaESoma() throws Exception {
		product("\"slug\":\"ano-pix\",\"name\":\"Ano\",\"billingType\":\"ASSINATURA\",\"frequency\":\"ANUAL\",\"priceCents\":7990,\"acceptsSinglePix\":true");
		product("\"slug\":\"ano-auto\",\"name\":\"Ano\",\"billingType\":\"ASSINATURA\",\"frequency\":\"ANUAL\",\"priceCents\":7990");
		assertThat(send("GET", "/api/v1/public/products/ano-pix", null).json().get("paymentMethods").toString())
				.isEqualTo("[\"PIX_AUTOMATICO\",\"PIX\"]");
		assertThat(buyWith("ano-auto", "ano@teste.com", "\"paymentMethod\":\"PIX\",").status()).isEqualTo(400);
		assertThat(buyWith("sementinha-completa", "ano@teste.com", "\"paymentMethod\":\"PIX_AUTOMATICO\",").status()).isEqualTo(400);
		Instant[] end = new Instant[2];
		for (int i = 0; i < 2; i++) {
			Reply reply = send("POST", "/api/v1/public/checkout",
					"{\"productSlug\":\"ano-pix\",\"paymentMethod\":\"PIX\",\"buyer\":{\"name\":\"Ana\",\"email\":\"ano@teste.com\"}}");
			assertThat(reply.status()).as(reply.body()).isEqualTo(201);
			String id = reply.json().get("id").asString();
			assertThat(reply.json().get("pix").get("copyPaste").asString()).startsWith("000201PIX");
			webhook(charged("OPENPIX:CHARGE_COMPLETED", id, 7990));
			JsonNode access = order(id).get("access");
			assertThat(access.get("granted").asBoolean()).isTrue();
			end[i] = Instant.parse(access.get("validUntil").asString());
			assertThat(jdbc.queryForObject("select count(*) from subscriptions where order_id = ?", Integer.class, UUID.fromString(id))).isZero();
		}
		assertThat(end[0]).isBetween(Instant.now().plus(364, ChronoUnit.DAYS), Instant.now().plus(367, ChronoUnit.DAYS));
		// Renovou antes de vencer: soma um ano ao que faltava.
		assertThat(end[1]).isAfter(end[0].plus(364, ChronoUnit.DAYS));
	}

	@Test
	void planosEExemploDeCupomNascemEscondidos() throws Exception {
		assertThat(jdbc.queryForList("select slug from products where slug like 'sementinha-%al' and status = 'INATIVO'", String.class))
				.containsExactlyInAnyOrder("sementinha-mensal", "sementinha-trimestral", "sementinha-semestral", "sementinha-anual");
		assertThat(send("GET", "/api/v1/public/products/sementinha-anual", null).status()).isEqualTo(404);
	}

	// ------------------------------------------------------- conta do cliente

	private static final java.security.KeyPair GOOGLE = googleKeys();

	private static java.security.KeyPair googleKeys() {
		try {
			var generator = java.security.KeyPairGenerator.getInstance("RSA");
			generator.initialize(2048);
			var keys = generator.generateKeyPair();
			WOOVI.answers.put("GET /google-keys", new com.nimbusds.jose.jwk.JWKSet(new com.nimbusds.jose.jwk.RSAKey.Builder(
					(java.security.interfaces.RSAPublicKey) keys.getPublic()).keyID("g1").build()).toString());
			return keys;
		}
		catch (Exception failure) {
			throw new IllegalStateException(failure);
		}
	}

	private static String credential(java.security.KeyPair keys, String sub, String email, String audience, String issuer,
			long seconds, boolean verified) throws Exception {
		var token = new com.nimbusds.jwt.SignedJWT(
				new com.nimbusds.jose.JWSHeader.Builder(com.nimbusds.jose.JWSAlgorithm.RS256).keyID("g1").build(),
				new com.nimbusds.jwt.JWTClaimsSet.Builder().subject(sub).issuer(issuer).audience(audience)
						.claim("email", email).claim("email_verified", verified).claim("name", "Ana Lima")
						.expirationTime(java.util.Date.from(Instant.now().plusSeconds(seconds))).build());
		token.sign(new com.nimbusds.jose.crypto.RSASSASigner(keys.getPrivate()));
		return token.serialize();
	}

	private Reply google(String credential) throws Exception {
		return send("POST", "/api/v1/customer/auth/google", "{\"credential\":\"" + credential + "\"}");
	}

	private String customer(String email) throws Exception {
		Reply reply = google(credential(GOOGLE, "sub-" + email, email, "site-id", "https://accounts.google.com", 3600, true));
		assertThat(reply.status()).as(reply.body()).isEqualTo(200);
		return "Bearer " + reply.json().get("accessToken").asString();
	}

	private Reply mine(String method, String path, String body, String session) throws Exception {
		return send(method, "/api/v1/customer" + path, body, "Authorization", session);
	}

	@Test
	void soEntraComTokenDoGoogleFeitoParaASementinha() throws Exception {
		String google = "https://accounts.google.com";
		assertThat(google(credential(GOOGLE, "s", "a@gmail.com", "app-id", "accounts.google.com", 3600, true)).status()).isEqualTo(200);
		assertThat(google(credential(GOOGLE, "s", "a@gmail.com", "outro-site", google, 3600, true)).status()).isEqualTo(401);
		assertThat(google(credential(GOOGLE, "s", "a@gmail.com", "site-id", "https://falso.com", 3600, true)).status()).isEqualTo(401);
		assertThat(google(credential(GOOGLE, "s", "a@gmail.com", "site-id", google, -3600, true)).status()).isEqualTo(401);
		assertThat(google(credential(GOOGLE, "s", "a@gmail.com", "site-id", google, 3600, false)).status()).isEqualTo(401);
		var forged = java.security.KeyPairGenerator.getInstance("RSA").generateKeyPair();
		assertThat(google(credential(forged, "s", "a@gmail.com", "site-id", google, 3600, true)).status()).isEqualTo(401);
		assertThat(google("lixo").status()).isEqualTo(401);
		assertThat(jdbc.queryForObject("select count(*) from customers where google_sub = 's'", Integer.class)).isEqualTo(1);
		assertThat(send("POST", "/api/v1/dev/customers/login", "{\"email\":\"a@gmail.com\"}").status()).isEqualTo(404);
	}

	@Test
	void clienteNaoEntraNoPainelNemAdminNaConta() throws Exception {
		String session = customer("curioso@gmail.com");
		assertThat(mine("GET", "/me", null, session).json().get("email").asString()).isEqualTo("curioso@gmail.com");
		assertThat(send("GET", "/api/v1/admin/orders", null, "Authorization", session).status()).isEqualTo(403);
		assertThat(send("GET", "/api/v1/auth/me", null, "Authorization", session).status()).isEqualTo(403);
		assertThat(mine("GET", "/purchases", null, token()).status()).isEqualTo(403);
		assertThat(send("GET", "/api/v1/customer/purchases", null).status()).isEqualTo(401);
		assertThat(mine("POST", "/auth/logout", null, session).status()).isEqualTo(204);
		assertThat(mine("GET", "/me", null, session).status()).isEqualTo(401);
	}

	@Test
	void contaMostraMensalidadesPagasEFormaDePagamento() throws Exception {
		product("\"slug\":\"mes-conta\",\"name\":\"Mês\",\"billingType\":\"ASSINATURA\",\"frequency\":\"MENSAL\",\"priceCents\":1490");
		String session = customer("dona@gmail.com");
		// Logada, com outro e-mail na compra: fica na conta do mesmo jeito.
		String id = buyWith("mes-conta", "outro-email@teste.com", "", "Authorization", session).json().get("id").asString();
		webhook(installment("assinatura-" + id, 1));
		webhook(installment("assinatura-" + id, 2));
		JsonNode purchase = mine("GET", "/purchases", null, session).json().get(0);
		assertThat(purchase.get("order").get("paymentMethod").asString()).isEqualTo("PIX_AUTOMATICO");
		assertThat(purchase.get("payments")).hasSize(2);
		assertThat(purchase.get("renewal").get("status").asString()).isEqualTo("ATIVA");
		assertThat(mine("GET", "/access", null, session).json().get(0).get("accessKey").asString()).isEqualTo("completa");
		assertThat(admin("GET", "/subscriptions?status=ATIVA", null).json().get("items")).anySatisfy(item -> {
			assertThat(item.get("orderId").asString()).isEqualTo(id);
			assertThat(item.get("paidInstallments").asLong()).isEqualTo(2);
		});

		String stranger = customer("estranha@gmail.com");
		assertThat(mine("GET", "/purchases", null, stranger).json()).isEmpty();
		assertThat(mine("POST", "/purchases/" + id + "/cancel", null, stranger).status()).isEqualTo(404);
		assertThat(mine("POST", "/purchases/" + id + "/cancel", null, session).json().get("renewal").get("status").asString())
				.isEqualTo("CANCELADA");
		assertThat(WOOVI.calls).anyMatch(c -> c.route().equals("PUT /api/v1/subscriptions/assinatura-" + id + "/cancel"));
		assertThat(mine("GET", "/access", null, session).json()).hasSize(1);
	}

	@Test
	void compraSemLoginSoApareceParaQuemProvaSerDono() throws Exception {
		String gmail = buy("compradora@gmail.com").get("id").asString();
		webhook(charged("OPENPIX:CHARGE_COMPLETED", gmail, 1990));
		assertThat(mine("GET", "/purchases", null, customer("compradora@gmail.com")).json()).hasSize(1);

		// Fora do Gmail o Google nao garante o dono do e-mail: precisa do CPF ou do codigo.
		JsonNode other = buy("compradora@empresa.com");
		webhook(charged("OPENPIX:CHARGE_COMPLETED", other.get("id").asString(), 1990));
		String session = customer("compradora@empresa.com");
		assertThat(mine("GET", "/purchases", null, session).json()).isEmpty();
		String claim = "{\"email\":\"compradora@empresa.com\",\"document\":\"%s\"}";
		assertThat(mine("POST", "/purchases/claim", claim.formatted("SEM-ERRADO22"), session).json()).isEmpty();
		assertThat(mine("POST", "/purchases/claim", claim.formatted(other.get("code").asString()), session).json()).hasSize(1);
		assertThat(mine("POST", "/purchases/claim", claim.formatted(other.get("code").asString()), customer("ladra@gmail.com")).json()).isEmpty();
	}

	// ---------------------------------------------------------------- desenhos

	private static final byte[] WEBP = "RIFF0000WEBPconteudo".getBytes();

	private static String drawing(String slug, boolean free, String status, Integer price) {
		return """
				{"slug":"%s","title":"T","bibleReference":"R","theme":"T","scene":"C","invitation":"I","question":"Q","lessonValue":"V","lesson":"L","free":%s,"status":"%s","version":2,"priceCents":%s}"""
				.formatted(slug, free, status, price);
	}

	private Reply upload(String id, java.util.Map<String, byte[]> files) throws Exception {
		var body = new java.io.ByteArrayOutputStream();
		for (var file : files.entrySet()) {
			body.write(("--x\r\nContent-Disposition: form-data; name=\"files\"; filename=\"" + file.getKey()
					+ "\"\r\nContent-Type: application/octet-stream\r\n\r\n").getBytes());
			body.write(file.getValue());
			body.write("\r\n".getBytes());
		}
		body.write("--x--\r\n".getBytes());
		HttpResponse<String> response = http.send(HttpRequest.newBuilder(
				URI.create("http://127.0.0.1:" + port + "/api/v1/admin/drawings/" + id + "/files"))
				.header("Authorization", token()).header("Content-Type", "multipart/form-data; boundary=x")
				.POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray())).build(), HttpResponse.BodyHandlers.ofString());
		return new Reply(response.statusCode(), response.body(), response);
	}

	private static java.util.Map<String, byte[]> art(String map) throws Exception {
		var zipped = new java.io.ByteArrayOutputStream();
		try (var gzip = new java.util.zip.GZIPOutputStream(zipped)) {
			gzip.write(map.getBytes());
		}
		return java.util.Map.of("capa.webp", WEBP, "linhas.webp", WEBP, "mapa.raw", map.getBytes(), "mapa.bin",
				zipped.toByteArray(), "areas.json", "{\"areas\":[]}".getBytes());
	}

	/** Cria, envia a arte e ativa. */
	private String publish(String slug, boolean free) throws Exception {
		String id = admin("POST", "/drawings", drawing(slug, free, "INATIVO", 490)).json().get("id").asString();
		Reply uploaded = upload(id, art("12345678"));
		assertThat(uploaded.status()).as(uploaded.body()).isEqualTo(200);
		assertThat(admin("PUT", "/drawings/" + id, drawing(slug, free, "ATIVO", null)).status()).isEqualTo(200);
		return id;
	}

	private void sell(String slug) throws Exception {
		assertThat(jdbc.update("update products set status = 'ATIVO' where slug = ?", "desenho-" + slug)).isEqualTo(1);
	}

	private Reply art(String slug, String name, String... headers) throws Exception {
		return send("GET", "/api/v1/drawings/" + slug + "/files/" + name, null, headers);
	}

	private JsonNode seen(String slug, String... headers) throws Exception {
		for (JsonNode item : send("GET", "/api/v1/drawings", null, headers).json()) {
			if (item.get("slug").asString().equals(slug)) {
				return item;
			}
		}
		return null;
	}

	private void buyLoggedIn(String slug, String session) throws Exception {
		Reply reply = send("POST", "/api/v1/public/checkout", "{\"productSlug\":\"" + slug
				+ "\",\"buyer\":{\"name\":\"Ana\",\"email\":\"x@teste.com\"}}", "Authorization", session);
		assertThat(reply.status()).as(reply.body()).isEqualTo(201);
		webhook(charged("OPENPIX:CHARGE_COMPLETED", reply.json().get("id").asString(), reply.json().get("amountCents").asLong()));
	}

	@Test
	void desenhoPagoSoSaiParaQuemComprouAquele() throws Exception {
		publish("daniel", false);
		publish("jonas", false);
		sell("daniel");
		JsonNode closed = seen("daniel");
		assertThat(closed.get("unlocked").asBoolean()).isFalse();
		assertThat(closed.get("files")).isEmpty();
		assertThat(closed.get("offer").get("productSlug").asString()).isEqualTo("desenho-daniel");
		assertThat(closed.get("offer").get("price").asString()).isEqualTo("R$ 4,90");
		assertThat(seen("jonas").get("offer").isNull()).isTrue();
		assertThat(art("daniel", "capa.webp").status()).isEqualTo(200);
		for (String name : List.of("linhas.webp", "mapa.bin", "mapa.raw", "areas.json")) {
			Reply refused = art("daniel", name);
			assertThat(refused.status()).as(name).isEqualTo(401);
			assertThat(refused.body()).doesNotContain("conteudo", "areas\":");
		}
		assertThat(art("daniel", "linhas.webp").json().get("code").asString()).isEqualTo("ENTRE_NA_CONTA");
		String session = customer("pintora@gmail.com");
		assertThat(art("daniel", "linhas.webp", "Authorization", session).json().get("code").asString()).isEqualTo("DESENHO_BLOQUEADO");
		assertThat(art("daniel", "linhas.webp", "Authorization", token()).status()).isEqualTo(401);

		// Pedido sem pagar ainda nao abre nada.
		send("POST", "/api/v1/public/checkout", "{\"productSlug\":\"desenho-daniel\",\"buyer\":{\"name\":\"Ana\",\"email\":\"x@teste.com\"}}", "Authorization", session);
		assertThat(art("daniel", "linhas.webp", "Authorization", session).status()).isEqualTo(403);
		buyLoggedIn("desenho-daniel", session);
		Reply mine = art("daniel", "linhas.webp", "Authorization", session);
		assertThat(mine.status()).isEqualTo(200);
		assertThat(mine.body()).contains("conteudo");
		assertThat(mine.raw().headers().firstValue("Cache-Control").orElseThrow()).contains("private", "no-cache");
		assertThat(mine.raw().headers().firstValue("Content-Type")).hasValue("image/webp");
		assertThat(art("jonas", "linhas.webp", "Authorization", session).status()).isEqualTo(403);
		assertThat(seen("daniel", "Authorization", session).get("files")).hasSize(4);
		assertThat(seen("daniel", "Authorization", session).get("offlineUntil").isNull()).isTrue();

		// Fora do catalogo, quem comprou continua com o desenho; os outros nem sabem que existe.
		jdbc.update("update drawings set status = 'INATIVO' where slug = 'daniel'");
		assertThat(art("daniel", "linhas.webp", "Authorization", session).status()).isEqualTo(200);
		assertThat(seen("daniel", "Authorization", session)).isNotNull();
		assertThat(seen("daniel")).isNull();
		assertThat(art("daniel", "capa.webp").status()).isEqualTo(404);
		assertThat(art("daniel", "linhas.webp").status()).isEqualTo(404);
	}

	@Test
	void assinaturaAbreTodosEFechaQuandoVence() throws Exception {
		publish("moises", false);
		product("\"slug\":\"mes-desenho\",\"name\":\"Mês\",\"billingType\":\"ASSINATURA\",\"frequency\":\"MENSAL\",\"priceCents\":990,\"acceptsSinglePix\":true");
		String session = customer("assinante@gmail.com");
		Reply reply = buyWith("mes-desenho", "assinante@gmail.com", "\"paymentMethod\":\"PIX\",", "Authorization", session);
		String id = reply.json().get("id").asString();
		webhook(charged("OPENPIX:CHARGE_COMPLETED", id, 990));
		assertThat(art("moises", "linhas.webp", "Authorization", session).status()).isEqualTo(200);
		Instant offline = Instant.parse(seen("moises", "Authorization", session).get("offlineUntil").asString());
		assertThat(offline).isBetween(Instant.now().plus(6, ChronoUnit.DAYS), Instant.now().plus(8, ChronoUnit.DAYS));
		jdbc.update("update orders set access_until = now() - interval '1 minute' where id = ?", UUID.fromString(id));
		assertThat(art("moises", "linhas.webp", "Authorization", session).status()).isEqualTo(403);
		assertThat(seen("moises", "Authorization", session).get("unlocked").asBoolean()).isFalse();
	}

	@Test
	void limitaQuantoCadaContaBaixaPorDia() throws Exception {
		publish("zaqueu", false);
		sell("zaqueu");
		String session = customer("copiadora@gmail.com");
		buyLoggedIn("desenho-zaqueu", session);
		String etag = null;
		for (int i = 0; i < 6; i++) {
			Reply reply = art("zaqueu", "linhas.webp", "Authorization", session);
			assertThat(reply.status()).isEqualTo(200);
			etag = reply.raw().headers().firstValue("ETag").orElseThrow();
		}
		assertThat(art("zaqueu", "linhas.webp", "Authorization", session).json().get("code").asString()).isEqualTo("LIMITE_DE_DOWNLOADS");
		// Conferir se mudou nao baixa nada, entao nao conta.
		assertThat(art("zaqueu", "linhas.webp", "Authorization", session, "If-None-Match", etag).status()).isEqualTo(304);
		assertThat(art("zaqueu", "linhas.webp", "If-None-Match", etag).status()).isEqualTo(401);
	}

	@Test
	void desenhoGratisAbreSemLoginESaiDeVenda() throws Exception {
		String id = publish("ovelha", true);
		assertThat(art("ovelha", "linhas.webp").status()).isEqualTo(200);
		assertThat(seen("ovelha").get("unlocked").asBoolean()).isTrue();
		assertThat(jdbc.queryForObject("select count(*) from products where slug = 'desenho-ovelha'", Integer.class)).isZero();
		assertThat(admin("PUT", "/drawings/" + id, drawing("ovelha", false, "ATIVO", null)).status()).isEqualTo(400);
		assertThat(admin("PUT", "/drawings/" + id, drawing("ovelha", false, "ATIVO", 590)).json().get("productStatus").asString()).isEqualTo("INATIVO");
		assertThat(art("ovelha", "linhas.webp").status()).isEqualTo(401);
		sell("ovelha");
		assertThat(admin("PUT", "/drawings/" + id, drawing("ovelha", true, "ATIVO", null)).json().get("productStatus").asString()).isEqualTo("INATIVO");
	}

	@Test
	void arteErradaNaoEntraEMapaNovoSobeAVersao() throws Exception {
		String id = admin("POST", "/drawings", drawing("arca", false, "INATIVO", 490)).json().get("id").asString();
		assertThat(admin("PUT", "/drawings/" + id, drawing("arca", false, "ATIVO", null)).json().get("code").asString()).isEqualTo("FALTAM_ARQUIVOS");
		assertThat(admin("PUT", "/drawings/" + id, drawing("outro", false, "INATIVO", null)).status()).isEqualTo(400);
		assertThat(upload(id, java.util.Map.of("../../capa.webp", WEBP)).status()).isEqualTo(400);
		assertThat(upload(id, java.util.Map.of("linhas.webp", "<script>".getBytes())).status()).isEqualTo(400);
		assertThat(upload(id, java.util.Map.of("linhas.webp", new byte[3 * 1024 * 1024])).status()).isEqualTo(413);
		assertThat(upload(id, art("12345678")).json().get("version").asInt()).isEqualTo(2);
		assertThat(upload(id, art("12345678")).json().get("version").asInt()).isEqualTo(2);
		assertThat(upload(id, java.util.Map.of("mapa.raw", "87654321".getBytes())).status()).isEqualTo(400);
		assertThat(upload(id, art("87654321")).json().get("version").asInt()).isEqualTo(3);
		assertThat(send("POST", "/api/v1/admin/drawings", drawing("x", false, "INATIVO", 490)).status()).isEqualTo(401);
	}

	// ------------------------------------------------------------ ZIP da compra

	private static byte[] zip(int bytes) throws Exception {
		var out = new java.io.ByteArrayOutputStream();
		try (var zip = new java.util.zip.ZipOutputStream(out)) {
			zip.putNextEntry(new java.util.zip.ZipEntry("desenho.pdf"));
			byte[] content = new byte[bytes];
			new java.util.Random(7).nextBytes(content);
			zip.write(content);
		}
		return out.toByteArray();
	}

	private Reply sendZip(String productId, String name, byte[] content, String session) throws Exception {
		HttpResponse<String> response = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port
				+ "/api/v1/admin/products/" + productId + "/file?name=" + java.net.URLEncoder.encode(name, "UTF-8")))
				.header("Authorization", session).header("Content-Type", "application/zip")
				.PUT(HttpRequest.BodyPublishers.ofByteArray(content)).build(), HttpResponse.BodyHandlers.ofString());
		return new Reply(response.statusCode(), response.body(), response);
	}

	private HttpResponse<byte[]> download(String token) throws Exception {
		return http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1/public/downloads/" + token + "/file"))
				.header("X-Forwarded-For", ip).build(), HttpResponse.BodyHandlers.ofByteArray());
	}

	private String kit(String slug) throws Exception {
		return product("\"slug\":\"" + slug + "\",\"name\":\"Kit\",\"billingType\":\"AVULSO\",\"priceCents\":990");
	}

	private String buyKit(String slug, boolean pay) throws Exception {
		Reply reply = send("POST", "/api/v1/public/checkout", "{\"productSlug\":\"" + slug + "\",\"buyer\":{\"name\":\"Ana\",\"email\":\"" + slug + "@teste.com\"}}");
		assertThat(reply.status()).as(reply.body()).isEqualTo(201);
		String id = reply.json().get("id").asString();
		if (pay) {
			webhook(charged("OPENPIX:CHARGE_COMPLETED", id, 990));
		}
		return id;
	}

	private String link(String orderId) throws Exception {
		String path = order(orderId).get("download").get("path").asString();
		assertThat(path).startsWith("/baixar/#");
		return path.substring("/baixar/#".length());
	}

	@Test
	void zipSoSaiDepoisDePagoEChegaInteiro() throws Exception {
		String product = kit("kit-ferias");
		byte[] zip = zip(2_500_000);
		assertThat(sendZip(product, "Kit de férias.zip", zip, token()).status()).isEqualTo(204);
		String id = buyKit("kit-ferias", false);
		assertThat(order(id).get("download").isNull()).isTrue();
		webhook(charged("OPENPIX:CHARGE_COMPLETED", id, 990));
		JsonNode download = order(id).get("download");
		assertThat(download.get("sizeBytes").asLong()).isEqualTo(zip.length);
		assertThat(Instant.parse(download.get("expiresAt").asString())).isBetween(Instant.now().plus(23, ChronoUnit.HOURS), Instant.now().plus(25, ChronoUnit.HOURS));

		String token = link(id);
		JsonNode info = send("GET", "/api/v1/public/downloads/" + token, null).json();
		assertThat(info.get("fileName").asString()).isEqualTo("Kit de férias.zip");
		assertThat(info.get("filePath").asString()).isEqualTo("/api/v1/public/downloads/" + token + "/file");
		HttpResponse<byte[]> file = download(token);
		assertThat(file.statusCode()).isEqualTo(200);
		assertThat(file.body()).isEqualTo(zip);
		assertThat(file.headers().firstValue("Content-Type")).hasValue("application/zip");
		assertThat(file.headers().firstValue("Cache-Control")).hasValue("no-store");
		assertThat(file.headers().firstValue("Content-Disposition").orElseThrow()).startsWith("attachment;").contains("Kit%20de%20f%C3%A9rias.zip");

		JsonNode sale = admin("GET", "/orders/" + id, null).json();
		assertThat(sale.get("downloads").get("downloads").asInt()).isEqualTo(1);
		assertThat(sale.get("download").get("path").asString()).startsWith("/baixar/#");
		for (JsonNode item : admin("GET", "/products", null).json()) {
			assertThat(item.get("file").isNull()).isEqualTo(!item.get("id").asString().equals(product) && jdbc.queryForObject(
					"select count(*) from product_files where product_id = ?", Integer.class, UUID.fromString(item.get("id").asString())) == 0);
		}
		assertThat(send("GET", "/baixar/", null).body()).contains("Baixar o ZIP");
	}

	@Test
	void linkMudadoVencidoOuSemCompraNaoBaixa() throws Exception {
		String product = kit("kit-link");
		sendZip(product, "a.zip", zip(1000), token());
		String id = buyKit("kit-link", true), token = link(id);
		byte[] bytes = java.util.Base64.getUrlDecoder().decode(token);
		// Trocar o pedido ou esticar o prazo quebra a assinatura.
		for (int position : new int[] { 0, 15, 20, 30 }) {
			byte[] changed = bytes.clone();
			changed[position] ^= 1;
			assertThat(download(java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(changed)).statusCode()).isEqualTo(404);
		}
		assertThat(send("GET", "/api/v1/public/downloads/abc", null).json().get("code").asString()).isEqualTo("LINK_INVALIDO");
		assertThat(send("GET", "/api/v1/public/downloads/" + id, null).status()).isEqualTo(404);

		var expired = new online.sementinha.backend.downloads.DownloadLinks(productFiles, downloadProperties, jwtKey,
				java.time.Clock.offset(java.time.Clock.systemUTC(), java.time.Duration.ofHours(-25)))
				.create(UUID.fromString(id), UUID.fromString(product)).orElseThrow().path().substring("/baixar/#".length());
		assertThat(send("GET", "/api/v1/public/downloads/" + expired + "/file", null).json().get("code").asString()).isEqualTo("LINK_VENCIDO");
		// O link nao vale como login.
		assertThat(send("GET", "/api/v1/customer/me", null, "Authorization", "Bearer " + token).status()).isEqualTo(401);

		// A compra e conferida de novo a cada clique.
		jdbc.update("update orders set status = 'CANCELADO' where id = ?", UUID.fromString(id));
		assertThat(send("GET", "/api/v1/public/downloads/" + token + "/file", null).json().get("code").asString()).isEqualTo("ACESSO_ENCERRADO");
		jdbc.update("update orders set status = 'PAGO' where id = ?", UUID.fromString(id));
		assertThat(send("DELETE", "/api/v1/admin/products/" + product + "/file", null, "Authorization", token()).status()).isEqualTo(204);
		assertThat(send("GET", "/api/v1/public/downloads/" + token, null).json().get("code").asString()).isEqualTo("SEM_ARQUIVO");
		assertThat(order(id).get("download").isNull()).isTrue();
		assertThat(jdbc.queryForObject("select count(*) from product_file_parts p left join product_files f on f.id = p.file_id where f.id is null", Integer.class)).isZero();
	}

	@Test
	void compraBaixaAteOLimiteDoDiaMesmoComCliquesJuntos() throws Exception {
		sendZip(kit("kit-limite"), "a.zip", zip(1000), token());
		String id = buyKit("kit-limite", true), token = link(id);
		// Ver a pagina nao gasta download.
		for (int i = 0; i < 5; i++) {
			assertThat(send("GET", "/api/v1/public/downloads/" + token, null).status()).isEqualTo(200);
		}
		assertThat(send("HEAD", "/api/v1/public/downloads/" + token + "/file", null).status()).isEqualTo(200);
		assertThat(together(8, () -> download(token).statusCode()).stream().filter(status -> status == 200).count()).isEqualTo(3);
		// Link novo da mesma compra nao zera a conta.
		assertThat(send("GET", "/api/v1/public/downloads/" + link(id), null).json().get("code").asString()).isEqualTo("LIMITE_DE_DOWNLOADS");
	}

	@Test
	void zipErradoNaoEntraENaoApagaOAnterior() throws Exception {
		String product = kit("kit-errado");
		byte[] good = zip(1000);
		assertThat(sendZip(product, "bom.zip", good, token()).status()).isEqualTo(204);
		assertThat(sendZip(product, "x.zip", "nao sou zip".getBytes(), token()).status()).isEqualTo(400);
		assertThat(sendZip(product, "x.zip", java.util.Arrays.copyOf(good, good.length - 30), token()).status()).isEqualTo(400);
		assertThat(sendZip(product, "x.exe", good, token()).status()).isEqualTo(400);
		assertThat(sendZip(product, "x.zip", zip(3_500_000), token()).json().get("code").asString()).isEqualTo("ARQUIVO_GRANDE");
		assertThat(sendZip(UUID.randomUUID().toString(), "x.zip", good, token()).status()).isEqualTo(404);
		assertThat(sendZip(product, "x.zip", good, customer("curiosa@gmail.com")).status()).isEqualTo(403);
		assertThat(download(link(buyKit("kit-errado", true))).body()).isEqualTo(good);
		// Trocar o ZIP vale para quem ja comprou.
		byte[] other = zip(2000);
		assertThat(sendZip(product, "../../novo.zip", other, token()).status()).isEqualTo(204);
		assertThat(jdbc.queryForObject("select name from product_files where product_id = ?", String.class, UUID.fromString(product))).isEqualTo("..-..-novo.zip");
		assertThat(download(link(jdbc.queryForObject("select id::text from orders where product_slug = 'kit-errado'", String.class))).body()).isEqualTo(other);
	}

	@Test
	void swaggerEPainelAbrem() throws Exception {
		JsonNode docs = send("GET", "/v3/api-docs", null).json();
		assertThat(docs.get("paths").has("/api/v1/public/checkout")).isTrue();
		assertThat(docs.get("paths").get("/api/v1/admin/orders").get("get").has("security")).isTrue();
		assertThat(docs.get("paths").get("/api/v1/public/products").get("get").has("security")).isFalse();
		assertThat(send("GET", "/swagger-ui/index.html", null).status()).isEqualTo(200);
		assertThat(send("GET", "/painel/", null).body()).contains("Painel da Sementinha");
		Reply account = send("GET", "/conta/", null);
		assertThat(account.body()).contains("Minha conta");
		assertThat(account.raw().headers().firstValue("Content-Security-Policy").orElseThrow()).contains("https://accounts.google.com/gsi/client");
		assertThat(send("GET", "/painel/", null).raw().headers().firstValue("Content-Security-Policy").orElseThrow()).doesNotContain("google");
		assertThat(docs.get("paths").get("/api/v1/customer/purchases").get("get").get("security").toString()).contains("cliente");
		assertThat(docs.get("paths").get("/api/v1/customer/auth/google").get("post").has("security")).isFalse();
		assertThat(send("GET", "/api/v1/public/login-config", null).json().get("googleClientId").asString()).isEqualTo("site-id");
		assertThat(send("GET", "/rastreio.js", null).status()).isEqualTo(200);
		assertThat(send("GET", "/actuator/env", null).status()).isIn(401, 403);
	}

	private static <T> List<T> together(int times, Callable<T> action) throws Exception {
		try (var executor = Executors.newFixedThreadPool(times)) {
			List<Future<T>> futures = new ArrayList<>();
			for (int i = 0; i < times; i++) {
				futures.add(executor.submit(action));
			}
			List<T> results = new ArrayList<>();
			for (Future<T> future : futures) {
				results.add(future.get());
			}
			return results;
		}
	}
}
