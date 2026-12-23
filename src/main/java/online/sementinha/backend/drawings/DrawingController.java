package online.sementinha.backend.drawings;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;

import online.sementinha.backend.catalog.BillingType;
import online.sementinha.backend.catalog.Product;
import online.sementinha.backend.catalog.ProductRepository;
import online.sementinha.backend.catalog.ProductStatus;
import online.sementinha.backend.sales.Access;
import online.sementinha.backend.sales.CustomerAccess;
import online.sementinha.backend.security.Tokens;
import online.sementinha.backend.shared.ApiException;
import online.sementinha.backend.shared.Money;
import online.sementinha.backend.shared.RateLimiter;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** O que o aplicativo usa. A arte paga so sai daqui, e so para a conta que comprou. */
@RestController
@RequestMapping("/api/v1/drawings")
@Tag(name = "Desenhos")
public class DrawingController {

	private static final Logger LOGGER = LoggerFactory.getLogger(DrawingController.class);

	private final DrawingRepository repository;
	private final DrawingFiles files;
	private final ProductRepository products;
	private final CustomerAccess access;
	private final DrawingProperties properties;
	private final RateLimiter limiter;
	private final JdbcClient jdbc;
	private final Clock clock;

	public DrawingController(DrawingRepository repository, DrawingFiles files, ProductRepository products,
			CustomerAccess access, DrawingProperties properties, RateLimiter limiter, JdbcClient jdbc, Clock clock) {
		this.repository = repository;
		this.files = files;
		this.products = products;
		this.access = access;
		this.properties = properties;
		this.limiter = limiter;
		this.jdbc = jdbc;
		this.clock = clock;
	}

	public record DrawingFile(@Schema(example = "linhas.webp") String name,
			@Schema(example = "/api/v1/drawings/daniel/files/linhas.webp") String path, int sizeBytes,
			@Schema(description = "Mudou = baixe de novo.") String sha256) {
	}

	public record Offer(@Schema(description = "Use no checkout.", example = "desenho-daniel") String productSlug,
			long priceCents, String price) {
	}

	public record DrawingItem(@Schema(example = "daniel") String slug, String title, String bibleReference, String theme,
			String scene, String invitation, String question, String lessonValue, String lesson,
			@Schema(description = "Aumenta quando as áreas mudam: a pintura salva da versão antiga não serve.") int version,
			boolean free,
			@Schema(description = "true = quem está pedindo pode baixar.") boolean unlocked,
			@Schema(description = "Até quando o aplicativo pode abrir o desenho salvo sem perguntar de novo; null = para sempre.", nullable = true) Instant offlineUntil,
			@Schema(description = "Miniatura, aberta para todos.") String coverPath,
			@Schema(description = "A arte para pintar. Vazio enquanto está bloqueado.") List<DrawingFile> files,
			@Schema(description = "Preço para comprar só este; null = grátis ou fora de venda avulsa.", nullable = true) Offer offer) {
	}

	/** Se e por quanto tempo a pessoa pode usar um desenho. */
	private record Permission(boolean unlocked, Instant offlineUntil) {
	}

	@GetMapping
	@Operation(summary = "O catálogo de desenhos", description = "Sem login, mostra os grátis abertos e os outros bloqueados. Com o token do cliente, mostra também o que ele já pode pintar.")
	ResponseEntity<List<DrawingItem>> list(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt) {
		Map<String, Access> granted = granted(jwt);
		Map<UUID, List<DrawingFiles.Info>> art = files.all();
		Map<String, Product> offers = products.findByStatusOrderBySortOrderAscNameAsc(ProductStatus.ATIVO).stream()
				.filter(product -> product.getBillingType() == BillingType.AVULSO)
				.collect(Collectors.toMap(Product::getAccessKey, Function.identity(), (first, other) -> first));
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(repository
				.findAllByOrderBySortOrderAscTitleAsc().stream()
				.filter(drawing -> drawing.isActive() || granted.containsKey(drawing.accessKey()))
				.map(drawing -> item(drawing, permission(drawing, granted), art.getOrDefault(drawing.getId(), List.of()),
						offers.get(drawing.accessKey()))).toList());
	}

	@GetMapping("/{slug}/files/{name}")
	@Operation(summary = "Baixa um arquivo do desenho", description = """
			`capa.webp` e os desenhos grátis são abertos. Nos pagos, mande o token do cliente em `Authorization`:

			- 401 `ENTRE_NA_CONTA`: falta o login do adulto
			- 403 `DESENHO_BLOQUEADO`: a conta não comprou este desenho nem tem assinatura em dia
			- 429 `LIMITE_DE_DOWNLOADS`: a conta baixou arquivos demais hoje

			Guarde o arquivo no aparelho. Para conferir se mudou, mande o `ETag` em `If-None-Match`: 304 não gasta o limite.""")
	ResponseEntity<byte[]> file(@PathVariable String slug, @PathVariable String name,
			@RequestHeader(name = HttpHeaders.IF_NONE_MATCH, required = false) String known,
			@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt, HttpServletRequest http) {
		limiter.acquire("drawing", http.getRemoteAddr(), 300);
		Drawing drawing = repository.findBySlug(slug).orElseThrow(DrawingController::unknown);
		boolean open = drawing.isActive() && (drawing.isFree() || name.equals(DrawingFiles.COVER));
		if (!open) {
			requirePermission(drawing, jwt);
		}
		DrawingFiles.Info info = files.find(drawing.getId(), name).orElseThrow(DrawingController::unknown);
		// no-cache = pode guardar, mas pergunta aqui antes de usar; private = nenhum servidor no caminho guarda.
		CacheControl cache = open ? CacheControl.maxAge(Duration.ofHours(1)).cachePublic()
				: CacheControl.noCache().cachePrivate();
		if (known != null && known.contains(info.sha256())) {
			return ResponseEntity.status(HttpStatus.NOT_MODIFIED).eTag(info.sha256()).cacheControl(cache).build();
		}
		if (!open) {
			countDownload(Tokens.customerId(jwt));
		}
		return ResponseEntity.ok().eTag(info.sha256()).cacheControl(cache).varyBy(HttpHeaders.AUTHORIZATION)
				.contentType(DrawingFiles.type(name)).body(files.read(drawing.getId(), name));
	}

	private Map<String, Access> granted(Jwt jwt) {
		UUID customerId = Tokens.customerId(jwt);
		return customerId == null ? Map.of() : access.granted(customerId);
	}

	private void requirePermission(Drawing drawing, Jwt jwt) {
		Map<String, Access> granted = granted(jwt);
		if (permission(drawing, granted).unlocked()) {
			return;
		}
		if (!drawing.isActive()) {
			throw unknown();
		}
		if (Tokens.customerId(jwt) == null) {
			throw new ApiException(HttpStatus.UNAUTHORIZED, "ENTRE_NA_CONTA", "Entre na conta para abrir este desenho.");
		}
		throw new ApiException(HttpStatus.FORBIDDEN, "DESENHO_BLOQUEADO", "Compre este desenho ou assine para abrir.");
	}

	private Permission permission(Drawing drawing, Map<String, Access> granted) {
		if (drawing.isActive() && drawing.isFree()) {
			return new Permission(true, null);
		}
		Access own = granted.get(drawing.accessKey());
		Access all = drawing.isActive() ? granted.get(Drawing.ALL) : null;
		if (own == null && all == null) {
			return new Permission(false, null);
		}
		if (own != null && own.validUntil() == null || all != null && all.validUntil() == null) {
			return new Permission(true, null);
		}
		Instant end = own == null || all != null && all.validUntil().isAfter(own.validUntil()) ? all.validUntil()
				: own.validUntil();
		Instant recheck = clock.instant().plus(properties.offlineTolerance());
		return new Permission(true, end.isBefore(recheck) ? end : recheck);
	}

	private void countDownload(UUID customerId) {
		int today = jdbc.sql("""
				insert into drawing_downloads (customer_id, day, files) values (:customer, :day, 1)
				on conflict (customer_id, day) do update set files = drawing_downloads.files + 1 returning files""")
				.param("customer", customerId).param("day", LocalDate.now(clock)).query(Integer.class).single();
		if (today > properties.dailyDownloads()) {
			if (today == properties.dailyDownloads() + 1) {
				LOGGER.warn("[desenhos] conta {} passou de {} arquivos hoje", customerId, properties.dailyDownloads());
			}
			throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "LIMITE_DE_DOWNLOADS",
					"Esta conta baixou desenhos demais hoje. Tente de novo amanhã.");
		}
	}

	@Scheduled(cron = "0 40 3 * * *", zone = "America/Sao_Paulo")
	void deleteOldCounts() {
		jdbc.sql("delete from drawing_downloads where day < :limit").param("limit", LocalDate.now(clock).minusDays(90))
				.update();
	}

	private static ApiException unknown() {
		return ApiException.notFound("Desenho não encontrado.");
	}

	private static DrawingItem item(Drawing drawing, Permission permission, List<DrawingFiles.Info> art, Product product) {
		String base = "/api/v1/drawings/" + drawing.getSlug() + "/files/";
		List<DrawingFile> open = !permission.unlocked() ? List.of() : art.stream()
				.filter(file -> !file.name().equals(DrawingFiles.COVER))
				.map(file -> new DrawingFile(file.name(), base + file.name(), file.sizeBytes(), file.sha256())).toList();
		Offer offer = drawing.isFree() || product == null ? null
				: new Offer(product.getSlug(), product.getPriceCents(), Money.format(product.getPriceCents()));
		return new DrawingItem(drawing.getSlug(), drawing.getTitle(), drawing.getBibleReference(), drawing.getTheme(),
				drawing.getScene(), drawing.getInvitation(), drawing.getQuestion(), drawing.getLessonValue(),
				drawing.getLesson(), drawing.getVersion(), drawing.isFree(), permission.unlocked(),
				permission.offlineUntil(), base + DrawingFiles.COVER, open, offer);
	}
}
