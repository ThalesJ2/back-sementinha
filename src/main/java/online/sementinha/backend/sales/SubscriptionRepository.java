package online.sementinha.backend.sales;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface SubscriptionRepository extends JpaRepository<Subscription, UUID> {

	Optional<Subscription> findByOrderId(UUID orderId);

	@EntityGraph(attributePaths = "order")
	Optional<Subscription> findWithOrderById(UUID id);

	/** So o id: o pedido e travado antes de a assinatura ser lida. */
	@Query("select s.order.id from Subscription s where s.wooviId = :wooviId")
	Optional<UUID> findOrderIdByWooviId(String wooviId);

	@EntityGraph(attributePaths = "order")
	@Query("select s from Subscription s where :status is null or s.status = :status")
	Page<Subscription> search(SubscriptionStatus status, Pageable pageable);

	/** Primeira cobranca com desconto ja paga: falta voltar ao preco cheio na Woovi. */
	@EntityGraph(attributePaths = "order")
	@Query("""
			select s from Subscription s
			where not s.valueSynced and s.wooviId is not null and s.currentPeriodEnd is not null
			and s.status <> online.sementinha.backend.sales.SubscriptionStatus.CANCELADA
			order by s.updatedAt""")
	List<Subscription> findToSyncValue(Limit limit);

	@Query("""
			select s.order.id from Subscription s
			where s.status in (online.sementinha.backend.sales.SubscriptionStatus.ATIVA,
				online.sementinha.backend.sales.SubscriptionStatus.INADIMPLENTE)
			and s.currentPeriodEnd < :now and (s.lastCheckedAt is null or s.lastCheckedAt < :checkedBefore)
			order by s.currentPeriodEnd""")
	List<UUID> findDueToCheck(Instant now, Instant checkedBefore, Limit limit);
}
