package online.sementinha.backend.coupons;

import java.time.Clock;
import java.time.LocalDate;
import java.util.UUID;

import online.sementinha.backend.catalog.PaymentMethod;
import online.sementinha.backend.catalog.Product;
import online.sementinha.backend.shared.ApiException;
import online.sementinha.backend.shared.DatabaseLock;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CouponService {

	private final CouponRepository repository;
	private final DatabaseLock lock;
	private final JdbcClient jdbc;
	private final Clock clock;

	public CouponService(CouponRepository repository, DatabaseLock lock, JdbcClient jdbc, Clock clock) {
		this.repository = repository;
		this.lock = lock;
		this.jdbc = jdbc;
		this.clock = clock;
	}

	/** Quem esta comprando; o que nao se sabe fica null. */
	public record Person(String email, String cpf, UUID customerId) {
	}

	/** So consulta: nao reserva o cupom. */
	@Transactional(readOnly = true)
	public Price quote(Product product, PaymentMethod method, String code, Person person) {
		return price(product, method, Coupon.normalize(code), person);
	}

	/**
	 * Na compra, dentro da transacao que grava o pedido: quem usa o mesmo cupom
	 * entra em fila, entao a ultima unidade nao e vendida duas vezes.
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	public Price reserve(Product product, PaymentMethod method, String code, Person person) {
		String normalized = Coupon.normalize(code);
		if (normalized != null) {
			lock.acquire("cupom:" + normalized);
		}
		return price(product, method, normalized, person);
	}

	private Price price(Product product, PaymentMethod method, String code, Person person) {
		return Price.of(product, method, code == null ? null : usable(code, product, person));
	}

	private Coupon usable(String code, Product product, Person person) {
		Coupon coupon = repository.findByCode(code).filter(found -> found.getStatus() == Coupon.Status.ATIVO)
				.orElseThrow(() -> invalid("Cupom não encontrado."));
		LocalDate today = LocalDate.now(clock);
		if (coupon.getStartsOn() != null && today.isBefore(coupon.getStartsOn())) {
			throw invalid("Esse cupom ainda não começou a valer.");
		}
		if (coupon.getEndsOn() != null && today.isAfter(coupon.getEndsOn())) {
			throw invalid("Esse cupom venceu.");
		}
		if (!coupon.isFor(product.getId())) {
			throw invalid("Esse cupom não vale para este produto.");
		}
		if (coupon.isOncePerCustomer() && usedBy(coupon, person)) {
			throw invalid("Você já usou esse cupom.");
		}
		if (coupon.getMaxUses() != null && taken(coupon, person) >= coupon.getMaxUses()) {
			throw invalid("Esse cupom esgotou.");
		}
		return coupon;
	}

	/** Pix ainda no prazo segura a vaga; se vencer sem pagar, ela volta. A tentativa anterior da propria pessoa nao conta. */
	private long taken(Coupon coupon, Person person) {
		return jdbc.sql("""
				select count(*) from orders where coupon_id = :coupon
				and (status = 'PAGO' or status = 'PENDENTE' and buyer_email is distinct from cast(:email as varchar))""")
				.param("coupon", coupon.getId()).param("email", person.email()).query(Long.class).single();
	}

	private boolean usedBy(Coupon coupon, Person person) {
		return jdbc.sql("""
				select exists (select 1 from orders where coupon_id = :coupon and status = 'PAGO'
				and (buyer_email = cast(:email as varchar) or buyer_cpf = cast(:cpf as varchar)
				  or customer_id = cast(:customer as uuid)))""")
				.param("coupon", coupon.getId()).param("email", person.email()).param("cpf", person.cpf())
				.param("customer", person.customerId()).query(Boolean.class).single();
	}

	private static ApiException invalid(String message) {
		return new ApiException(HttpStatus.BAD_REQUEST, "CUPOM_INVALIDO", message);
	}
}
