package online.sementinha.backend;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Uma Woovi de mentira: responde como a documentacao diz e assina os avisos com a propria chave. */
class FakeWoovi {

	record Call(String route, String authorization, JsonNode body) {
	}

	private static final JsonMapper JSON = JsonMapper.builder().build();
	final List<Call> calls = new CopyOnWriteArrayList<>();
	/** Resposta forcada por rota ("GET /api/v1/charge/ID"). */
	final Map<String, String> answers = new ConcurrentHashMap<>();
	volatile boolean refusing;
	private final HttpServer server;
	private final KeyPair keys;

	FakeWoovi() {
		try {
			KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
			generator.initialize(2048);
			keys = generator.generateKeyPair();
			server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
			server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
			server.createContext("/", this::answer);
			server.start();
		}
		catch (Exception failure) {
			throw new IllegalStateException(failure);
		}
	}

	String url() {
		return "http://127.0.0.1:" + server.getAddress().getPort();
	}

	String publicKey() {
		String pem = "-----BEGIN PUBLIC KEY-----\n"
				+ Base64.getMimeEncoder().encodeToString(keys.getPublic().getEncoded()) + "\n-----END PUBLIC KEY-----\n";
		return Base64.getEncoder().encodeToString(pem.getBytes(StandardCharsets.US_ASCII));
	}

	String sign(String body) throws Exception {
		Signature signature = Signature.getInstance("SHA256withRSA");
		signature.initSign(keys.getPrivate());
		signature.update(body.getBytes(StandardCharsets.UTF_8));
		return Base64.getEncoder().encodeToString(signature.sign());
	}

	long count(String route, String correlationId) {
		return calls.stream().filter(call -> call.route().equals(route)
				&& call.body().path("correlationID").asString("").equals(correlationId)).count();
	}

	private void answer(HttpExchange exchange) throws IOException {
		byte[] raw = exchange.getRequestBody().readAllBytes();
		JsonNode body = raw.length == 0 ? JSON.createObjectNode() : JSON.readTree(raw);
		String route = exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath();
		calls.add(new Call(route, exchange.getRequestHeaders().getFirst("Authorization"), body));
		String id = body.path("correlationID").asString("");
		String response;
		int status = 200;
		if (refusing) {
			status = 400;
			response = "{\"error\":\"AppID invalido segredo-interno\"}";
		}
		else if (answers.containsKey(route)) {
			response = answers.get(route);
		}
		else {
			response = switch (route) {
				case "POST /api/v1/charge" -> """
						{"charge":{"globalID":"cobranca-%s","status":"ACTIVE","brCode":"000201PIX%s","paymentLinkUrl":"https://woovi.example/pay"}}"""
						.formatted(id, id);
				case "POST /api/v1/subscriptions" -> """
						{"subscription":{"globalID":"assinatura-%s","status":"ACTIVE","pixRecurring":{"emv":"000201AUTO%s","status":"CREATED"}}}"""
						.formatted(id, id);
				default -> "{}";
			};
		}
		byte[] out = response.getBytes(StandardCharsets.UTF_8);
		exchange.getResponseHeaders().add("Content-Type", "application/json");
		exchange.sendResponseHeaders(status, out.length);
		exchange.getResponseBody().write(out);
		exchange.close();
	}
}
