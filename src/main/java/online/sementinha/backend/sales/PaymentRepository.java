package online.sementinha.backend.sales;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface PaymentRepository extends JpaRepository<Payment, UUID> {

	List<Payment> findByOrderIdOrderByInstallmentNumber(UUID orderId);

	interface Count {
		UUID getOrderId();

		long getTotal();
	}

	@Query("select p.orderId as orderId, count(p) as total from Payment p where p.orderId in :orderIds group by p.orderId")
	List<Count> countByOrders(Collection<UUID> orderIds);

	boolean existsByOrderIdAndInstallmentNumber(UUID orderId, int installmentNumber);
}
