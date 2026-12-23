package online.sementinha.backend.reports;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;

import online.sementinha.backend.SementinhaApplication;
import online.sementinha.backend.shared.ApiException;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Qual rede, campanha e video trazem gente e venda. */
@RestController
@RequestMapping("/api/v1/admin")
@Tag(name = "Painel · Vendas")
public class AcquisitionController {

	private static final int MAX_ROWS = 200;

	private final JdbcClient jdbc;
	private final Clock clock;

	public AcquisitionController(JdbcClient jdbc, Clock clock) {
		this.jdbc = jdbc;
		this.clock = clock;
	}

	/** O nome da coluna sai daqui, nunca do pedido. As duas tabelas usam os mesmos nomes. */
	public enum Dimension {
		CANAL("channel"), ORIGEM("utm_source"), MEIO("utm_medium"), CAMPANHA("utm_campaign"), CONTEUDO("utm_content"),
		TERMO("utm_term");

		private final String column;

		Dimension(String column) {
			this.column = column;
		}
	}

	public record Row(
			@Schema(description = "Só as dimensões pedidas. Nulo = o link não trazia esse valor.") Map<Dimension, String> group,
			long visitors, long openedCheckout,
			@Schema(description = "Compras novas pagas; mensalidade seguinte não conta como venda.") long sales,
			@Schema(description = "Todo o dinheiro que entrou, com as mensalidades.") long revenueCents,
			@Schema(description = "Vendas a cada 100 visitantes; nulo sem visitantes.") Double conversionPercent) {
	}

	public record Acquisition(LocalDate from, LocalDate to, Set<Dimension> groupBy, List<Row> rows) {
	}

	@GetMapping("/acquisition")
	@Transactional(readOnly = true)
	@Operation(summary = "Visitas e vendas por canal, origem, campanha ou vídeo", description = "Sem datas, os últimos 30 dias. A venda é da última origem conhecida nos 30 dias antes da compra; `direto` só quando não houve outra. Traz até 200 linhas.")
	Acquisition acquisition(@Parameter(description = "Primeiro dia (AAAA-MM-DD)") @RequestParam(required = false) LocalDate from,
			@Parameter(description = "Último dia, incluído") @RequestParam(required = false) LocalDate to,
			@Parameter(description = "Uma ou mais, separadas por vírgula") @RequestParam(defaultValue = "ORIGEM,CAMPANHA") Set<Dimension> groupBy) {
		LocalDate last = to == null ? LocalDate.now(clock) : to;
		LocalDate first = from == null ? last.minusDays(29) : from;
		long length = ChronoUnit.DAYS.between(first, last) + 1;
		if (length < 1 || length > 366) {
			throw ApiException.invalid("Escolha um período de 1 a 366 dias.");
		}
		if (groupBy.isEmpty()) {
			throw ApiException.invalid("Escolha como agrupar.");
		}
		Set<Dimension> dimensions = EnumSet.copyOf(groupBy);
		return new Acquisition(first, last, dimensions, rows(first, last, dimensions));
	}

	private List<Row> rows(LocalDate from, LocalDate to, Collection<Dimension> dimensions) {
		String columns = dimensions.stream().map(dimension -> dimension.column).collect(Collectors.joining(", "));
		// union all em vez de join: null (link sem campanha) nao casa com null num join.
		return jdbc.sql("""
				select %1$s, sum(visitors), sum(opened), sum(sales), sum(revenue) from (
				  select %1$s, count(distinct visitor_id) as visitors, 0 as opened, 0 as sales, 0 as revenue
				  from site_sessions where started_at >= :from and started_at < :to group by %1$s
				  union all
				  select %1$s, 0, count(distinct s.visitor_id), 0, 0
				  from site_sessions s join site_events e on e.session_id = s.id
				  where e.type = 'CHECKOUT_ABERTO' and e.created_at >= :from and e.created_at < :to group by %1$s
				  union all
				  select %1$s, 0, 0, count(*) filter (where p.installment_number = 1), sum(p.amount_cents)
				  from payments p join orders o on o.id = p.order_id
				  where p.paid_at >= :from and p.paid_at < :to group by %1$s
				) parts
				group by %1$s
				order by sum(revenue) desc, sum(visitors) desc, %1$s limit %2$d""".formatted(columns, MAX_ROWS))
				.param("from", Timestamp.from(from.atStartOfDay(SementinhaApplication.ZONE).toInstant()))
				.param("to", Timestamp.from(to.plusDays(1).atStartOfDay(SementinhaApplication.ZONE).toInstant()))
				.query((row, index) -> {
					Map<Dimension, String> group = new EnumMap<>(Dimension.class);
					int column = 1;
					for (Dimension dimension : dimensions) {
						group.put(dimension, row.getString(column++));
					}
					long visitors = row.getLong(column);
					long sales = row.getLong(column + 2);
					return new Row(group, visitors, row.getLong(column + 1), sales, row.getLong(column + 3),
							visitors == 0 ? null : Math.round(sales * 1000.0 / visitors) / 10.0);
				}).list();
	}
}
