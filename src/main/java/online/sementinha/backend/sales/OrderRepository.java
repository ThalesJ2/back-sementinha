package online.sementinha.backend.sales;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface OrderRepository extends JpaRepository<Order, UUID>, JpaSpecificationExecutor<Order> {

	/** Toda mudanca num pedido passa por aqui: webhook, conferencia e painel ficam em fila. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select o from Order o where o.id = :id")
	Optional<Order> lockById(UUID id);

	Optional<Order> findByIdempotencyKey(String key);

	List<Order> findByBuyerEmailAndStatus(String email, OrderStatus status);

	/** O fim do ultimo plano pago num Pix so dessa pessoa. */
	@Query("""
			select max(o.accessUntil) from Order o where o.buyerEmail = :email and o.accessKey = :accessKey
			and o.status = online.sementinha.backend.sales.OrderStatus.PAGO""")
	Optional<Instant> findLastAccessUntil(String email, String accessKey);

	/**
	 * As compras de uma conta: as feitas logado e, quando o Google garante o
	 * e-mail, as feitas sem login com ele ({@code email} null = nao garante).
	 */
	@Query("""
			select o from Order o
			where (o.customerId = :customerId or o.customerId is null and o.buyerEmail = :email)
			and o.status in (online.sementinha.backend.sales.OrderStatus.PAGO,
				online.sementinha.backend.sales.OrderStatus.PENDENTE)
			order by o.createdAt desc""")
	List<Order> findOwned(UUID customerId, String email, Limit limit);

	@Query("""
			select o.id from Order o
			where o.status = online.sementinha.backend.sales.OrderStatus.PENDENTE and o.createdAt < :createdBefore
			and (o.lastCheckedAt is null or o.lastCheckedAt < :checkedBefore)
			order by o.createdAt""")
	List<UUID> findToCheck(Instant createdBefore, Instant checkedBefore, Limit limit);
}
