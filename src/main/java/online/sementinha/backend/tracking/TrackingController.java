package online.sementinha.backend.tracking;

import java.util.UUID;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import online.sementinha.backend.shared.RateLimiter;
import online.sementinha.backend.tracking.TrackingService.EventType;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "Público · Visitas")
public class TrackingController {

	private final TrackingService service;
	private final RateLimiter limiter;

	public TrackingController(TrackingService service, RateLimiter limiter) {
		this.service = service;
		this.limiter = limiter;
	}

	public record EventRequest(
			@Schema(description = "Número aleatório que o navegador guarda (UUID). O mesmo vai no checkout.") @NotNull UUID visitorId,
			@NotNull EventType type,
			@Schema(description = "Caminho da página; o que vem depois de ? é descartado.", example = "/") @Size(max = 2000) String path,
			@Schema(example = "sementinha-completa") @Size(max = 200) String productSlug,
			@Schema(description = "document.referrer; só o domínio é guardado.") @Size(max = 4000) String referrer,
			@Schema(example = "tiktok") @Size(max = 1000) String utmSource,
			@Schema(example = "bio") @Size(max = 1000) String utmMedium,
			@Schema(example = "natal-2026") @Size(max = 1000) String utmCampaign,
			@Schema(description = "Qual peça da campanha: o vídeo, o banner.", example = "ep1-lapis-amarelo") @Size(max = 1000) String utmContent,
			@Schema(description = "Palavra comprada no anúncio de busca.") @Size(max = 1000) String utmTerm) {
	}

	@PostMapping("/api/v1/public/events")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(summary = "Registra uma visita ou ação no site", description = "O script /rastreio.js já faz tudo isto sozinho. Não guarda IP nem dado pessoal. Robô e excesso de chamadas também recebem 204, mas não são contados.")
	void event(@Valid @RequestBody EventRequest request, HttpServletRequest http) {
		if (!limiter.tryAcquire("event", http.getRemoteAddr(), 120)) {
			return;
		}
		service.record(new TrackingService.Event(request.visitorId(), request.type(), request.path(),
				request.productSlug(), request.referrer(), request.utmSource(), request.utmMedium(),
				request.utmCampaign(), request.utmContent(), request.utmTerm()), http.getHeader(HttpHeaders.USER_AGENT));
	}
}
