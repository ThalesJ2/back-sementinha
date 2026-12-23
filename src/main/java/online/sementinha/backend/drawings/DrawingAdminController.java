package online.sementinha.backend.drawings;

import java.io.IOException;
import java.time.Clock;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import online.sementinha.backend.catalog.BillingType;
import online.sementinha.backend.catalog.Product;
import online.sementinha.backend.catalog.ProductRepository;
import online.sementinha.backend.catalog.ProductStatus;
import online.sementinha.backend.shared.ApiException;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/admin/drawings")
@Tag(name = "Painel · Desenhos")
public class DrawingAdminController {

	private final DrawingRepository repository;
	private final DrawingFiles files;
	private final ProductRepository products;
	private final Clock clock;

	public DrawingAdminController(DrawingRepository repository, DrawingFiles files, ProductRepository products,
			Clock clock) {
		this.repository = repository;
		this.files = files;
		this.products = products;
		this.clock = clock;
	}

	public record DrawingRequest(
			@Schema(description = "Nome no endereço. Não muda depois de criado.", example = "daniel")
			@NotBlank @Size(max = 50) @Pattern(regexp = "[a-z0-9]+(-[a-z0-9]+)*", message = "use letras minúsculas, números e hífen") String slug,
			@NotBlank @Size(max = 100) String title,
			@Schema(example = "Daniel 6, versículos 1 a 23") @NotBlank @Size(max = 120) String bibleReference,
			@NotBlank @Size(max = 60) String theme,
			@NotBlank @Size(max = 500) String scene,
			@NotBlank @Size(max = 300) String invitation,
			@NotBlank @Size(max = 300) String question,
			@NotBlank @Size(max = 120) String lessonValue,
			@NotBlank @Size(max = 500) String lesson,
			@NotNull Boolean free,
			@Schema(description = "ATIVO só depois de enviar os 5 arquivos.") @NotNull Drawing.Status status,
			Integer sortOrder,
			@Schema(description = "Só ao criar; vazio = 1.") @Min(1) Integer version,
			@Schema(description = "Preço avulso, em centavos. Obrigatório quando o desenho pago ainda não tem produto; depois, mude em Produtos.")
			@Min(100) @Max(100_000_00) Long priceCents) {
	}

	public record DrawingDetails(UUID id, String slug, String title, String bibleReference, String theme, String scene,
			String invitation, String question, String lessonValue, String lesson, boolean free, Drawing.Status status,
			int sortOrder, int version, List<String> missingFiles,
			@Schema(description = "O produto que vende só este desenho.", nullable = true) UUID productId,
			@Schema(nullable = true) Long priceCents, @Schema(nullable = true) ProductStatus productStatus) {

		static DrawingDetails of(Drawing drawing, List<DrawingFiles.Info> art, Product product) {
			List<String> present = art.stream().map(DrawingFiles.Info::name).toList();
			return new DrawingDetails(drawing.getId(), drawing.getSlug(), drawing.getTitle(), drawing.getBibleReference(),
					drawing.getTheme(), drawing.getScene(), drawing.getInvitation(), drawing.getQuestion(),
					drawing.getLessonValue(), drawing.getLesson(), drawing.isFree(), drawing.getStatus(),
					drawing.getSortOrder(), drawing.getVersion(),
					DrawingFiles.NAMES.stream().filter(name -> !present.contains(name)).toList(),
					product == null ? null : product.getId(), product == null ? null : product.getPriceCents(),
					product == null ? null : product.getStatus());
		}
	}

	@GetMapping
	@Transactional(readOnly = true)
	@Operation(summary = "Lista todos os desenhos, inclusive os escondidos")
	List<DrawingDetails> list() {
		Map<UUID, List<DrawingFiles.Info>> art = files.all();
		Map<String, Product> bySlug = products.findAll().stream()
				.collect(Collectors.toMap(Product::getSlug, Function.identity()));
		return repository.findAllByOrderBySortOrderAscTitleAsc().stream().map(drawing -> DrawingDetails.of(drawing,
				art.getOrDefault(drawing.getId(), List.of()), bySlug.get(drawing.accessKey()))).toList();
	}

	@PostMapping
	@Transactional
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(summary = "Cria um desenho", description = "Crie INATIVO, envie os arquivos e depois ative. Se for pago, cria junto o produto que vende só ele, escondido até você pôr à venda em Produtos.")
	DrawingDetails create(@Valid @RequestBody DrawingRequest request) {
		if (repository.existsBySlug(request.slug())) {
			throw ApiException.conflict("SLUG_EM_USO", "Já existe um desenho com esse endereço.");
		}
		return save(new Drawing(request.slug(), request.version(), clock.instant()), request);
	}

	@PutMapping("/{id}")
	@Transactional
	@Operation(summary = "Altera a ficha de um desenho", description = "Esconder não tira o desenho de quem comprou só ele.")
	DrawingDetails update(@PathVariable UUID id, @Valid @RequestBody DrawingRequest request) {
		Drawing drawing = find(id);
		if (!drawing.getSlug().equals(request.slug())) {
			throw ApiException.invalid("O endereço não muda: as compras e as pinturas salvas dependem dele.");
		}
		return save(drawing, request);
	}

	@PostMapping(path = "/{id}/files", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	@Transactional
	@Operation(summary = "Envia a arte", description = "Campo `files`, um ou mais: capa.webp, linhas.webp, mapa.bin, mapa.raw e areas.json, até 2 MB cada. São os arquivos que o `npm run arte` do aplicativo gera.")
	DrawingDetails upload(@PathVariable UUID id, @RequestPart("files") List<MultipartFile> uploaded) throws IOException {
		Drawing drawing = find(id);
		Map<String, byte[]> content = new HashMap<>();
		for (MultipartFile file : uploaded) {
			content.put(String.valueOf(file.getOriginalFilename()), file.getBytes());
		}
		if (files.save(id, content)) {
			drawing.artChanged(clock.instant());
		}
		return details(drawing);
	}

	private DrawingDetails save(Drawing drawing, DrawingRequest request) {
		drawing.update(request, clock.instant());
		if (drawing.isActive() && (drawing.getId() == null || files.of(drawing.getId()).size() < DrawingFiles.NAMES.size())) {
			throw ApiException.conflict("FALTAM_ARQUIVOS", "Envie os 5 arquivos da arte antes de ativar o desenho.");
		}
		Drawing saved = repository.saveAndFlush(drawing);
		product(saved, request.priceCents());
		return details(saved);
	}

	/** Todo desenho pago tem um produto; desenho que virou gratis sai de venda. */
	private void product(Drawing drawing, Long priceCents) {
		Product product = products.findBySlug(drawing.accessKey()).orElse(null);
		if (drawing.isFree()) {
			if (product != null) {
				product.hide(clock.instant());
			}
			return;
		}
		if (product == null) {
			if (priceCents == null) {
				throw ApiException.invalid("Informe o preço do desenho avulso.");
			}
			products.saveAndFlush(Product.single(drawing.accessKey(), "Desenho: " + drawing.getTitle(), drawing.getScene(),
					priceCents, 100 + drawing.getSortOrder(), clock.instant()));
		}
	}

	private DrawingDetails details(Drawing drawing) {
		return DrawingDetails.of(drawing, files.of(drawing.getId()), products.findBySlug(drawing.accessKey()).orElse(null));
	}

	private Drawing find(UUID id) {
		return repository.findById(id).orElseThrow(() -> ApiException.notFound("Desenho não encontrado."));
	}
}
