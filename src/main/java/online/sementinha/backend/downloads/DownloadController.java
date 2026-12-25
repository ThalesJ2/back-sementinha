package online.sementinha.backend.downloads;

import java.nio.charset.StandardCharsets;
import java.time.Instant;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;

import online.sementinha.backend.sales.Order;
import online.sementinha.backend.sales.OrderRepository;
import online.sementinha.backend.sales.OrderView;
import online.sementinha.backend.shared.ApiException;
import online.sementinha.backend.shared.RateLimiter;

import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** O link nao basta: a compra e conferida de novo a cada clique. */
@RestController
@RequestMapping("/api/v1/public/downloads/{token}")
@Tag(name = "Público · Download")
public class DownloadController {

	private static final MediaType ZIP = MediaType.parseMediaType("application/zip");

	private final DownloadLinks links;
	private final DownloadCounter counter;
	private final ProductFiles files;
	private final OrderRepository orders;
	private final OrderView view;
	private final RateLimiter limiter;

	public DownloadController(DownloadLinks links, DownloadCounter counter, ProductFiles files, OrderRepository orders,
			OrderView view, RateLimiter limiter) {
		this.links = links;
		this.counter = counter;
		this.files = files;
		this.orders = orders;
		this.view = view;
		this.limiter = limiter;
	}

	public record DownloadInfo(String productName, String fileName, long sizeBytes, Instant expiresAt,
			@Schema(example = "/api/v1/public/downloads/AbC123/file") String filePath) {
	}

	private record Delivery(Order order, ProductFiles.Info file, Instant expiresAt) {
	}

	@GetMapping
	@Operation(summary = "O que o link baixa", description = """
			É o que a página `/baixar/` mostra. Não conta como download. Erros, os mesmos do arquivo:

			- 404 `LINK_INVALIDO`: o link foi mudado ou copiado pela metade
			- 410 `LINK_VENCIDO`: passou do prazo; consulte o pedido para receber outro
			- 403 `ACESSO_ENCERRADO`: a assinatura terminou
			- 404 `SEM_ARQUIVO`: o ZIP foi tirado do produto
			- 429 `LIMITE_DE_DOWNLOADS`: a compra baixou vezes demais hoje""")
	ResponseEntity<DownloadInfo> info(@PathVariable String token, HttpServletRequest http) {
		Delivery delivery = check(token, http);
		counter.requireAvailable(delivery.order().getId());
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new DownloadInfo(
				delivery.order().getProductName(), delivery.file().name(), delivery.file().sizeBytes(),
				delivery.expiresAt(), "/api/v1/public/downloads/" + token + "/file"));
	}

	@GetMapping("/file")
	@Operation(summary = "Baixa o ZIP")
	ResponseEntity<Resource> file(@PathVariable String token, HttpServletRequest http) {
		Delivery delivery = check(token, http);
		ProductFiles.Info file = delivery.file();
		ResponseEntity.BodyBuilder response = ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(ZIP)
				.contentLength(file.sizeBytes()).header("X-Robots-Tag", "noindex")
				.header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
						.filename(file.name(), StandardCharsets.UTF_8).build().toString());
		if (HttpMethod.HEAD.matches(http.getMethod())) {
			return response.build();
		}
		counter.count(delivery.order().getId());
		return response.body(new InputStreamResource(files.open(file)));
	}

	private Delivery check(String token, HttpServletRequest http) {
		limiter.acquire("download", http.getRemoteAddr(), 60);
		DownloadLinks.Ticket ticket = links.read(token);
		Order order = orders.findById(ticket.orderId())
				.orElseThrow(() -> ApiException.notFound("Compra não encontrada."));
		if (!view.access(order).granted()) {
			throw new ApiException(HttpStatus.FORBIDDEN, "ACESSO_ENCERRADO", "O acesso desta compra terminou.");
		}
		ProductFiles.Info file = files.find(order.getProductId()).orElseThrow(() -> new ApiException(
				HttpStatus.NOT_FOUND, "SEM_ARQUIVO", "O arquivo desta compra não está disponível. Fale com a gente."));
		return new Delivery(order, file, ticket.expiresAt());
	}
}
