package online.sementinha.backend.downloads;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import online.sementinha.backend.shared.ApiException;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Quantas vezes cada compra baixou o ZIP. */
@Component
public class DownloadCounter {

	private final JdbcClient jdbc;
	private final DownloadProperties properties;
	private final Clock clock;

	public DownloadCounter(JdbcClient jdbc, DownloadProperties properties, Clock clock) {
		this.jdbc = jdbc;
		this.properties = properties;
		this.clock = clock;
	}

	public record Total(long downloads, Instant lastAt) {
	}

	public Total total(UUID orderId) {
		return jdbc.sql("select coalesce(sum(downloads), 0), max(last_at) from order_downloads where order_id = :order")
				.param("order", orderId).query((row, index) -> new Total(row.getLong(1),
						row.getTimestamp(2) == null ? null : row.getTimestamp(2).toInstant())).single();
	}

	/** Para avisar na pagina, antes do clique. */
	void requireAvailable(UUID orderId) {
		int today = jdbc.sql("select downloads from order_downloads where order_id = :order and day = :day")
				.param("order", orderId).param("day", LocalDate.now(clock)).query(Integer.class).optional().orElse(0);
		if (today >= properties.dailyLimit()) {
			throw tooMany();
		}
	}

	/** Confere e soma num comando so: cliques ao mesmo tempo nao passam do limite. */
	void count(UUID orderId) {
		int counted = jdbc.sql("""
				insert into order_downloads (order_id, day, downloads, last_at) values (:order, :day, 1, :now)
				on conflict (order_id, day) do update set downloads = order_downloads.downloads + 1, last_at = excluded.last_at
				where order_downloads.downloads < :limit""")
				.param("order", orderId).param("day", LocalDate.now(clock)).param("now", Timestamp.from(clock.instant()))
				.param("limit", properties.dailyLimit()).update();
		if (counted == 0) {
			throw tooMany();
		}
	}

	private static ApiException tooMany() {
		return new ApiException(HttpStatus.TOO_MANY_REQUESTS, "LIMITE_DE_DOWNLOADS",
				"Esta compra já foi baixada muitas vezes hoje. Tente de novo amanhã.");
	}
}
