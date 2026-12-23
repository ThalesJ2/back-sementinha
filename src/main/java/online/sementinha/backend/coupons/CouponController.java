package online.sementinha.backend.coupons;

import java.time.Clock;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import online.sementinha.backend.catalog.ProductRepository;
import online.sementinha.backend.shared.ApiException;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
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
@RequestMapping("/api/v1/admin/coupons")
@Tag(name = "Painel · Cupons")
public class CouponController {

	private final CouponRepository repository;
	private final ProductRepository products;
	private final JdbcClient jdbc;
	private final Clock clock;

	public CouponController(CouponRepository repository, ProductRepository products, JdbcClient jdbc, Clock clock) {
		this.repository = repository;
		this.products = products;
		this.jdbc = jdbc;
		this.clock = clock;
	}

	public record CouponRequest(
			@Schema(description = "O que a pessoa digita. Maiúsculas e minúsculas dão no mesmo.", example = "BEMVINDO10")
			@NotNull @Pattern(regexp = "\\s*[A-Za-z0-9_-]{3,40}\\s*", message = "use de 3 a 40 letras, números, _ ou -") String code,
			@NotNull Coupon.DiscountType discountType,
			@Schema(description = "PERCENTUAL: de 1 a 99. VALOR: em centavos.", example = "10") @NotNull @Min(1) @Max(100_000_00) Long discountValue,
			@Schema(description = "No Pix Automático, desconto só na primeira cobrança ou em todas.") @NotNull Coupon.AppliesTo appliesTo,
			@Schema(description = "Primeiro dia; vazio = já vale.") LocalDate startsOn,
			@Schema(description = "Último dia, incluído; vazio = não vence.") LocalDate endsOn,
			@Schema(description = "Quantas vendas no total; vazio = sem limite.") @Min(1) Integer maxUses,
			@Schema(description = "Uma vez por pessoa (e-mail, CPF ou conta); vazio = sim.") Boolean oncePerCustomer,
			@NotNull Coupon.Status status,
			@Schema(description = "Ids dos produtos; vazio = todos.") Set<UUID> productIds) {
	}

	public record CouponResponse(UUID id, String code, Coupon.DiscountType discountType, long discountValue,
			Coupon.AppliesTo appliesTo, LocalDate startsOn, LocalDate endsOn, Integer maxUses, boolean oncePerCustomer,
			Coupon.Status status, Set<UUID> productIds,
			@Schema(description = "Vendas pagas com o cupom.") long uses,
			@Schema(description = "Quanto essas vendas já renderam, com as mensalidades.") long revenueCents) {

		static CouponResponse of(Coupon coupon, Usage usage) {
			return new CouponResponse(coupon.getId(), coupon.getCode(), coupon.getDiscountType(),
					coupon.getDiscountValue(), coupon.getAppliesTo(), coupon.getStartsOn(), coupon.getEndsOn(),
					coupon.getMaxUses(), coupon.isOncePerCustomer(), coupon.getStatus(), coupon.getProductIds(),
					usage.uses(), usage.revenueCents());
		}
	}

	record Usage(long uses, long revenueCents) {
	}

	@GetMapping
	@Transactional(readOnly = true)
	@Operation(summary = "Lista os cupons e quanto cada um vendeu")
	List<CouponResponse> list() {
		Map<UUID, Usage> usage = usage();
		return repository.findAllByOrderByCreatedAtDesc().stream()
				.map(coupon -> CouponResponse.of(coupon, usage.getOrDefault(coupon.getId(), new Usage(0, 0)))).toList();
	}

	@PostMapping
	@Transactional
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(summary = "Cria um cupom")
	CouponResponse create(@Valid @RequestBody CouponRequest request) {
		return save(new Coupon(clock.instant()), request);
	}

	@PutMapping("/{id}")
	@Transactional
	@Operation(summary = "Altera um cupom", description = "Vale para as próximas compras. Quem já comprou continua com o desconto que recebeu.")
	CouponResponse update(@PathVariable UUID id, @Valid @RequestBody CouponRequest request) {
		return save(repository.findById(id).orElseThrow(() -> ApiException.notFound("Cupom não encontrado.")), request);
	}

	private CouponResponse save(Coupon coupon, CouponRequest request) {
		if (request.discountType() == Coupon.DiscountType.PERCENTUAL && request.discountValue() > 99) {
			throw ApiException.invalid("O desconto vai de 1% a 99%.");
		}
		if (request.startsOn() != null && request.endsOn() != null && request.endsOn().isBefore(request.startsOn())) {
			throw ApiException.invalid("O último dia precisa ser depois do primeiro.");
		}
		if (request.productIds() != null
				&& products.findAllById(request.productIds()).size() != request.productIds().size()) {
			throw ApiException.invalid("Um dos produtos não existe.");
		}
		repository.findByCode(Coupon.normalize(request.code())).filter(other -> !other.getId().equals(coupon.getId()))
				.ifPresent(other -> {
					throw ApiException.conflict("CUPOM_EM_USO", "Já existe um cupom com esse código.");
				});
		coupon.update(request, clock.instant());
		Coupon saved = repository.saveAndFlush(coupon);
		return CouponResponse.of(saved, usage().getOrDefault(saved.getId(), new Usage(0, 0)));
	}

	private Map<UUID, Usage> usage() {
		Map<UUID, Usage> usage = new HashMap<>();
		jdbc.sql("""
				select o.coupon_id, count(distinct o.id), coalesce(sum(p.amount_cents), 0)
				from orders o join payments p on p.order_id = o.id where o.coupon_id is not null group by 1""")
				.query(row -> {
					usage.put(row.getObject(1, UUID.class), new Usage(row.getLong(2), row.getLong(3)));
				});
		return usage;
	}
}
