package online.sementinha.backend.reports;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;

import online.sementinha.backend.SementinhaApplication;
import online.sementinha.backend.shared.ApiException;
import online.sementinha.backend.tracking.TrackingProperties;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Os numeros do painel. O dinheiro sai sempre de payments: so conta o que entrou de verdade. */
@RestController
@RequestMapping("/api/v1/admin")
@Tag(name = "Painel · Vendas")
public class DashboardController {

	private final JdbcClient jdbc;
	private final TrackingProperties tracking;
	private final Clock clock;

	public DashboardController(JdbcClient jdbc, TrackingProperties tracking, Clock clock) {
		this.jdbc = jdbc;
		this.tracking = tracking;
		this.clock = clock;
	}

	public record Totals(
			@Schema(description = "Dinheiro que entrou, com as parcelas.") long revenueCents,
			@Schema(description = "Pedidos pagos (compra nova).") long sales,
			long averageTicketCents,
			long visitors,
			@Schema(description = "De cada 100 visitantes, quantos compraram.") double conversionPercent) {
	}

	public record Subscriptions(long active, long overdue,
			@Schema(description = "Quanto as assinaturas ativas rendem por mês.") long monthlyRevenueCents) {
	}

	public record Day(LocalDate date, long revenueCents, long sales, long visitors) {
	}

	@Schema(description = "Pessoas em cada passo.")
	public record Funnel(long visited, long sawProduct, long openedCheckout, long generatedPix, long paid) {
	}

	public record ProductSales(String name, long sales, long revenueCents) {
	}

	public record Source(String source, long visitors, long sales, long revenueCents) {
	}

	public record Dashboard(LocalDate from, LocalDate to, Totals totals, Totals previous, Subscriptions subscriptions,
			List<Day> days, Funnel funnel, List<ProductSales> products, List<Source> sources) {
	}

	public record Online(long visitors, List<PageCount> pages) {
	}

	public record PageCount(String path, long visitors) {
	}

	@GetMapping("/dashboard")
	@Transactional(readOnly = true)
	@Operation(summary = "Resumo de vendas e visitas do período", description = "Sem datas, os últimos 30 dias. `previous` é o período anterior do mesmo tamanho, para comparar.")
	Dashboard dashboard(@Parameter(description = "Primeiro dia (AAAA-MM-DD)") @RequestParam(required = false) LocalDate from,
			@Parameter(description = "Último dia, incluído") @RequestParam(required = false) LocalDate to) {
		LocalDate last = to == null ? LocalDate.now(clock) : to;
		LocalDate first = from == null ? last.minusDays(29) : from;
		long length = ChronoUnit.DAYS.between(first, last) + 1;
		if (length < 1 || length > 366) {
			throw ApiException.invalid("Escolha um período de 1 a 366 dias.");
		}
		return new Dashboard(first, last, totals(first, last), totals(first.minusDays(length), first.minusDays(1)),
				subscriptions(), days(first, last), funnel(first, last), products(first, last), sources(first, last));
	}

	@GetMapping("/online")
	@Operation(summary = "Quem está no site agora", description = "Pessoas com a página aberta nos últimos 2 minutos.")
	Online online() {
		Timestamp since = Timestamp.from(clock.instant().minus(tracking.onlineWindow()));
		long visitors = jdbc.sql("select count(distinct visitor_id) from site_sessions where last_seen_at > :since")
				.param("since", since).query(Long.class).single();
		List<PageCount> pages = jdbc.sql("""
				select coalesce(e.path, '/') as path, count(distinct s.visitor_id) as visitors
				from site_sessions s
				join lateral (select path from site_events where session_id = s.id order by id desc limit 1) e on true
				where s.last_seen_at > :since
				group by 1 order by 2 desc, 1 limit 5""")
				.param("since", since).query(PageCount.class).list();
		return new Online(visitors, pages);
	}

	private static Map<String, Object> range(LocalDate from, LocalDate to) {
		return Map.of(
				"from", Timestamp.from(from.atStartOfDay(SementinhaApplication.ZONE).toInstant()),
				"to", Timestamp.from(to.plusDays(1).atStartOfDay(SementinhaApplication.ZONE).toInstant()));
	}

	private Totals totals(LocalDate from, LocalDate to) {
		return jdbc.sql("""
				select
				  (select coalesce(sum(amount_cents), 0) from payments where paid_at >= :from and paid_at < :to),
				  (select count(*) from orders where paid_at >= :from and paid_at < :to),
				  (select coalesce(avg(amount_cents), 0) from orders where paid_at >= :from and paid_at < :to),
				  (select count(distinct visitor_id) from site_sessions where started_at >= :from and started_at < :to),
				  (select count(distinct o.visitor_id) from orders o where o.paid_at >= :from and o.paid_at < :to
				    and exists (select 1 from site_sessions s where s.visitor_id = o.visitor_id))""")
				.params(range(from, to))
				.query((row, index) -> {
					long visitors = row.getLong(4);
					double conversion = visitors == 0 ? 0 : Math.round(row.getLong(5) * 1000.0 / visitors) / 10.0;
					return new Totals(row.getLong(1), row.getLong(2), Math.round(row.getDouble(3)), visitors, conversion);
				}).single();
	}

	private Subscriptions subscriptions() {
		return jdbc.sql("""
				select count(*) filter (where s.status = 'ATIVA'),
				       count(*) filter (where s.status = 'INADIMPLENTE'),
				       coalesce(sum(o.renewal_cents / case o.frequency when 'MENSAL' then 1.0 when 'TRIMESTRAL' then 3
				         when 'SEMESTRAL' then 6 else 12 end) filter (where s.status = 'ATIVA'), 0)
				from subscriptions s join orders o on o.id = s.order_id""")
				.query((row, index) -> new Subscriptions(row.getLong(1), row.getLong(2), Math.round(row.getDouble(3))))
				.single();
	}

	private List<Day> days(LocalDate from, LocalDate to) {
		return jdbc.sql("""
				with days as (select d::date as day from generate_series(cast(:first as date), cast(:last as date), interval '1 day') d),
				money as (select (paid_at at time zone 'America/Sao_Paulo')::date as day, sum(amount_cents) as total
				  from payments where paid_at >= :from and paid_at < :to group by 1),
				sales as (select (paid_at at time zone 'America/Sao_Paulo')::date as day, count(*) as total
				  from orders where paid_at >= :from and paid_at < :to group by 1),
				visits as (select (started_at at time zone 'America/Sao_Paulo')::date as day, count(distinct visitor_id) as total
				  from site_sessions where started_at >= :from and started_at < :to group by 1)
				select days.day, coalesce(money.total, 0), coalesce(sales.total, 0), coalesce(visits.total, 0)
				from days left join money using (day) left join sales using (day) left join visits using (day)
				order by days.day""")
				.params(range(from, to)).param("first", from).param("last", to)
				.query((row, index) -> new Day(row.getObject(1, LocalDate.class), row.getLong(2), row.getLong(3),
						row.getLong(4))).list();
	}

	/** Quem comprou sem passar pelo rastreio (bloqueador, por exemplo) conta pelo e-mail nos dois ultimos passos. */
	private Funnel funnel(LocalDate from, LocalDate to) {
		return jdbc.sql("""
				select
				  (select count(distinct visitor_id) from site_sessions where started_at >= :from and started_at < :to),
				  (select count(distinct visitor_id) from site_events where type = 'PRODUTO_VISTO' and created_at >= :from and created_at < :to),
				  (select count(distinct visitor_id) from site_events where type = 'CHECKOUT_ABERTO' and created_at >= :from and created_at < :to),
				  (select count(distinct coalesce(visitor_id::text, buyer_email)) from orders where br_code is not null and created_at >= :from and created_at < :to),
				  (select count(distinct coalesce(visitor_id::text, buyer_email)) from orders where status = 'PAGO' and created_at >= :from and created_at < :to)""")
				.params(range(from, to))
				.query((row, index) -> new Funnel(row.getLong(1), row.getLong(2), row.getLong(3), row.getLong(4),
						row.getLong(5))).single();
	}

	private List<ProductSales> products(LocalDate from, LocalDate to) {
		return jdbc.sql("""
				select o.product_name, count(*) filter (where p.installment_number = 1), sum(p.amount_cents)
				from payments p join orders o on o.id = p.order_id
				where p.paid_at >= :from and p.paid_at < :to
				group by 1 order by 3 desc, 1 limit 10""")
				.params(range(from, to))
				.query((row, index) -> new ProductSales(row.getString(1), row.getLong(2), row.getLong(3))).list();
	}

	private List<Source> sources(LocalDate from, LocalDate to) {
		return jdbc.sql("""
				with visits as (select utm_source as source, count(distinct visitor_id) as visitors
				  from site_sessions where started_at >= :from and started_at < :to group by 1),
				sales as (select o.utm_source as source, count(*) filter (where p.installment_number = 1) as sales, sum(p.amount_cents) as revenue
				  from payments p join orders o on o.id = p.order_id where p.paid_at >= :from and p.paid_at < :to group by 1)
				select source, coalesce(visitors, 0), coalesce(sales, 0), coalesce(revenue, 0)
				from visits full join sales using (source)
				order by 4 desc, 2 desc, 1 limit 10""")
				.params(range(from, to))
				.query((row, index) -> new Source(row.getString(1), row.getLong(2), row.getLong(3), row.getLong(4))).list();
	}
}
