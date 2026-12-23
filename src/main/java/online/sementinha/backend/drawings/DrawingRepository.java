package online.sementinha.backend.drawings;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface DrawingRepository extends JpaRepository<Drawing, UUID> {

	Optional<Drawing> findBySlug(String slug);

	boolean existsBySlug(String slug);

	List<Drawing> findAllByOrderBySortOrderAscTitleAsc();
}
