package online.sementinha.backend.woovi;

import java.io.IOException;
import java.time.Instant;
import java.util.UUID;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;

import online.sementinha.backend.shared.PageResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "Woovi")
public class WooviController {

	private static final Logger LOGGER = LoggerFactory.getLogger(WooviController.class);
	private static final int MAX_BODY = 256 * 1024;

	private final WebhookService service;
	private final WebhookSignature signature;
	private final WebhookEventRepository repository;
	private final WooviProperties properties;

	public WooviController(WebhookService service, WebhookSignature signature, WebhookEventRepository repository,
			WooviProperties properties) {
		this.service = service;
		this.signature = signature;
		this.repository = repository;
		this.properties = properties;
	}

	public record WooviStatus(
			@Schema(description = "SIMULADO, TESTE, PRODUCAO ou NAO_CONFIGURADO") WooviProperties.Mode mode,
			@Schema(description = "Último aviso recebido; null = nenhum até agora.", nullable = true) Instant lastWebhookAt) {
	}

	public record WebhookEventResponse(UUID id, String event, String correlationId, WebhookEvent.Outcome outcome,
			String reason, Instant receivedAt) {

		static WebhookEventResponse of(WebhookEvent event) {
			return new WebhookEventResponse(event.getId(), event.getEvent(), event.getCorrelationId(),
					event.getOutcome(), event.getReason(), event.getReceivedAt());
		}
	}

	@PostMapping("/api/v1/webhooks/woovi")
	@Operation(summary = "Recebe os avisos da Woovi", description = "Quem chama é a Woovi. A assinatura do cabeçalho x-webhook-signature é sempre conferida: sem ela, 401 e nada é gravado. 500 faz a Woovi enviar de novo.")
	ResponseEntity<Void> webhook(HttpServletRequest request,
			@RequestHeader(name = "x-webhook-signature", required = false) String header) throws IOException {
		byte[] body = request.getInputStream().readNBytes(MAX_BODY + 1);
		if (body.length > MAX_BODY) {
			return ResponseEntity.status(HttpStatus.CONTENT_TOO_LARGE).build();
		}
		if (!signature.matches(body, header)) {
			LOGGER.warn("[woovi] aviso recusado: assinatura {}", header == null ? "ausente" : "invalida");
			return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
		}
		return ResponseEntity.status(service.receive(body) ? HttpStatus.OK : HttpStatus.INTERNAL_SERVER_ERROR).build();
	}

	@GetMapping("/api/v1/admin/woovi/status")
	@Operation(summary = "Situação da ligação com a Woovi")
	WooviStatus status() {
		return new WooviStatus(properties.mode(), repository.findFirstByOrderByReceivedAtDesc()
				.map(WebhookEvent::getReceivedAt).orElse(null));
	}

	@GetMapping("/api/v1/admin/woovi/events")
	@Operation(summary = "Avisos recebidos da Woovi e o que foi feito com cada um")
	PageResponse<WebhookEventResponse> events(@RequestParam(defaultValue = "0") int page,
			@RequestParam(defaultValue = "20") int size) {
		return PageResponse.of(repository.findAll(PageRequest.of(Math.max(page, 0), Math.clamp(size, 1, 100),
				Sort.by(Sort.Direction.DESC, "receivedAt"))), WebhookEventResponse::of);
	}
}
