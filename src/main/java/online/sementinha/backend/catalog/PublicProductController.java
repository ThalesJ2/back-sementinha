package online.sementinha.backend.catalog;

import java.time.Duration;
import java.util.List;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;

import online.sementinha.backend.shared.ApiException;
import online.sementinha.backend.shared.Money;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/public/products")
@Tag(name = "Público · Produtos")
public class PublicProductController {

	/** Preco novo no painel chega ao site em no maximo um minuto. */
	private static final CacheControl CACHE = CacheControl.maxAge(Duration.ofMinutes(1)).cachePublic();

	private final ProductRepository repository;

	public PublicProductController(ProductRepository repository) {
		this.repository = repository;
	}

	public record PublicProduct(
			@Schema(description = "Use no checkout.", example = "sementinha-completa") String slug,
			@Schema(example = "Sementinha Completa") String name,
			String description,
			BillingType billingType,
			@Schema(description = "Só na assinatura.", nullable = true) BillingFrequency frequency,
			@Schema(description = "Como dá para pagar; a primeira é a padrão. PIX num plano paga um período e não renova.") List<PaymentMethod> paymentMethods,
			@Schema(example = "1990") long priceCents,
			@Schema(description = "Pronto para mostrar.", example = "R$ 19,90") String price,
			@Schema(description = "Preço antigo riscado, se houver.", nullable = true) Long compareAtCents,
			@Schema(nullable = true) String compareAtPrice,
			@Schema(nullable = true) String imageUrl,
			@Schema(description = "O que libera: `completa` = todos os desenhos; `desenho-...` = só aquele.", example = "completa") String accessKey) {

		static PublicProduct of(Product product) {
			return new PublicProduct(product.getSlug(), product.getName(), product.getDescription(),
					product.getBillingType(), product.getFrequency(), product.getPaymentMethods(), product.getPriceCents(),
					Money.format(product.getPriceCents()), product.getCompareAtCents(),
					product.getCompareAtCents() == null ? null : Money.format(product.getCompareAtCents()),
					product.getImageUrl(), product.getAccessKey());
		}
	}

	@GetMapping
	@Operation(summary = "Lista os produtos à venda, com o preço")
	ResponseEntity<List<PublicProduct>> list() {
		return ResponseEntity.ok().cacheControl(CACHE).body(repository
				.findByStatusOrderBySortOrderAscNameAsc(ProductStatus.ATIVO).stream().map(PublicProduct::of).toList());
	}

	@GetMapping("/{slug}")
	@Operation(summary = "Mostra o preço de um produto")
	ResponseEntity<PublicProduct> get(@PathVariable String slug) {
		return repository.findBySlugAndStatus(slug, ProductStatus.ATIVO)
				.map(product -> ResponseEntity.ok().cacheControl(CACHE).body(PublicProduct.of(product)))
				.orElseThrow(() -> ApiException.notFound("Produto não encontrado."));
	}
}
