package online.sementinha.backend.catalog;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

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

import online.sementinha.backend.downloads.ProductFiles;
import online.sementinha.backend.shared.ApiException;

import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/products")
@Tag(name = "Painel · Produtos")
public class ProductController {

	private final ProductRepository repository;
	private final ProductFiles files;
	private final Clock clock;

	public ProductController(ProductRepository repository, ProductFiles files, Clock clock) {
		this.repository = repository;
		this.files = files;
		this.clock = clock;
	}

	public record ProductRequest(
			@Schema(description = "Nome no endereço: letras minúsculas, números e hífen.", example = "clube-sementinha")
			@NotBlank @Size(max = 80) @Pattern(regexp = "[a-z0-9]+(-[a-z0-9]+)*", message = "use letras minúsculas, números e hífen")
			String slug,
			@Schema(example = "Clube Sementinha") @NotBlank @Size(max = 120) String name,
			@Size(max = 2000) String description,
			@NotNull BillingType billingType,
			@Schema(description = "Obrigatória na ASSINATURA; vazia no AVULSO.") BillingFrequency frequency,
			@Schema(description = "Em centavos.", example = "1490") @NotNull @Min(100) @Max(100_000_00) Long priceCents,
			@Schema(description = "Preço antigo riscado; maior que o preço.") @Max(100_000_00) Long compareAtCents,
			@Schema(description = "O que a compra libera no app. Repita a mesma chave se dois produtos liberam a mesma coisa.", example = "completa")
			@NotBlank @Size(max = 60) @Pattern(regexp = "[a-z0-9-]+", message = "use letras minúsculas, números e hífen")
			String accessKey,
			@Size(max = 500) @Pattern(regexp = "https://.+", message = "use um endereço https") String imageUrl,
			@NotNull ProductStatus status,
			@Schema(description = "Só no plano: também aceita um Pix único, que paga um período e não renova.") Boolean acceptsSinglePix,
			@Schema(description = "Ordem na lista; menor primeiro.") Integer sortOrder) {
	}

	public record ProductResponse(UUID id, String slug, String name, String description, BillingType billingType,
			BillingFrequency frequency, long priceCents, Long compareAtCents, String accessKey, String imageUrl,
			ProductStatus status, boolean acceptsSinglePix, int sortOrder, Instant updatedAt,
			@Schema(description = "O ZIP que a compra entrega.", nullable = true) ProductFile file) {

		static ProductResponse of(Product product, ProductFiles.Info file) {
			return new ProductResponse(product.getId(), product.getSlug(), product.getName(), product.getDescription(),
					product.getBillingType(), product.getFrequency(), product.getPriceCents(),
					product.getCompareAtCents(), product.getAccessKey(), product.getImageUrl(), product.getStatus(),
					product.isAcceptsSinglePix(), product.getSortOrder(), product.getUpdatedAt(),
					file == null ? null : new ProductFile(file.name(), file.sizeBytes(), file.updatedAt()));
		}
	}

	public record ProductFile(String name, long sizeBytes, Instant updatedAt) {
	}

	@GetMapping
	@Operation(summary = "Lista todos os produtos, inclusive os inativos")
	List<ProductResponse> list() {
		Map<UUID, ProductFiles.Info> byProduct = files.all();
		return repository.findAllByOrderBySortOrderAscNameAsc().stream()
				.map(product -> ProductResponse.of(product, byProduct.get(product.getId()))).toList();
	}

	@PostMapping
	@Transactional
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(summary = "Cria um produto avulso ou de assinatura")
	ProductResponse create(@Valid @RequestBody ProductRequest request) {
		return save(new Product(clock.instant()), request);
	}

	@PutMapping("/{id}")
	@Transactional
	@Operation(summary = "Altera um produto", description = "O preço novo vale para as próximas vendas. Pedidos já feitos e assinaturas em andamento continuam no preço em que foram contratados.")
	ProductResponse update(@PathVariable UUID id, @Valid @RequestBody ProductRequest request) {
		return save(repository.findById(id).orElseThrow(() -> ApiException.notFound("Produto não encontrado.")),
				request);
	}

	private ProductResponse save(Product product, ProductRequest request) {
		if ((request.billingType() == BillingType.ASSINATURA) != (request.frequency() != null)) {
			throw ApiException.invalid("A frequência é obrigatória na assinatura e fica vazia no produto avulso.");
		}
		if (request.compareAtCents() != null && request.compareAtCents() <= request.priceCents()) {
			throw ApiException.invalid("O preço antigo precisa ser maior que o preço atual.");
		}
		repository.findBySlug(request.slug()).filter(other -> !other.getId().equals(product.getId())).ifPresent(other -> {
			throw ApiException.conflict("SLUG_EM_USO", "Já existe um produto com esse endereço.");
		});
		product.update(request, clock.instant());
		Product saved = repository.save(product);
		return ProductResponse.of(saved, files.find(saved.getId()).orElse(null));
	}
}
