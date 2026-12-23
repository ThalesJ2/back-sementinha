package online.sementinha.backend.catalog;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ProductRepository extends JpaRepository<Product, UUID> {

	List<Product> findByStatusOrderBySortOrderAscNameAsc(ProductStatus status);

	List<Product> findAllByOrderBySortOrderAscNameAsc();

	Optional<Product> findBySlugAndStatus(String slug, ProductStatus status);

	Optional<Product> findBySlug(String slug);
}
