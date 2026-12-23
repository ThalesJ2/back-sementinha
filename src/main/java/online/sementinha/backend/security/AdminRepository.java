package online.sementinha.backend.security;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface AdminRepository extends JpaRepository<Admin, UUID> {

	Optional<Admin> findByEmail(String email);

	boolean existsByEmail(String email);

	/** Trava os admins ativos: dois desligamentos ao mesmo tempo nao deixam o painel sem ninguem. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select a from Admin a where a.active order by a.id")
	List<Admin> lockActive();
}
