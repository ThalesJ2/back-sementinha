package online.sementinha.backend.downloads;

import java.io.IOException;
import java.io.InputStream;
import java.util.UUID;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.parameters.RequestBody;
import io.swagger.v3.oas.annotations.tags.Tag;

import online.sementinha.backend.catalog.ProductRepository;
import online.sementinha.backend.shared.ApiException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/products/{id}/file")
@Tag(name = "Painel · Produtos")
public class ProductFileController {

	private static final Logger LOGGER = LoggerFactory.getLogger(ProductFileController.class);

	private final ProductFiles files;
	private final ProductRepository products;

	public ProductFileController(ProductFiles files, ProductRepository products) {
		this.files = files;
		this.products = products;
	}

	@PutMapping(consumes = "application/zip")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(summary = "Envia ou troca o ZIP do produto",
			description = "O corpo é o próprio arquivo, até 100 MB. Quem já comprou passa a baixar o novo.",
			requestBody = @RequestBody(required = true, content = @Content(mediaType = "application/zip",
					schema = @Schema(type = "string", format = "binary"))))
	void upload(@PathVariable UUID id, @Parameter(example = "kit-de-ferias.zip") @RequestParam String name,
			@Parameter(hidden = true) InputStream content, @AuthenticationPrincipal Jwt jwt) throws IOException {
		requireProduct(id);
		files.save(id, name, content);
		LOGGER.info("[downloads] admin {} trocou o ZIP do produto {}", jwt.getSubject(), id);
	}

	@DeleteMapping
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(summary = "Tira o ZIP do produto", description = "Quem já comprou também deixa de baixar.")
	void delete(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
		requireProduct(id);
		files.delete(id);
		LOGGER.info("[downloads] admin {} tirou o ZIP do produto {}", jwt.getSubject(), id);
	}

	private void requireProduct(UUID id) {
		if (!products.existsById(id)) {
			throw ApiException.notFound("Produto não encontrado.");
		}
	}
}
