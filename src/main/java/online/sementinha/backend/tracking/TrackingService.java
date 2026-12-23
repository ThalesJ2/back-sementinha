package online.sementinha.backend.tracking;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import online.sementinha.backend.shared.DatabaseLock;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Guarda quem entrou no site sem saber quem e: so um numero aleatorio do navegador. */
@Service
public class TrackingService {

	private static final Logger LOGGER = LoggerFactory.getLogger(TrackingService.class);
	/** Robos, previas de link (WhatsApp, Facebook) e ferramentas nao sao gente. */
	private static final Pattern BOT = Pattern.compile("bot|crawl|spider|slurp|preview|facebookexternalhit|whatsapp|"
			+ "telegram|slack|discord|embedly|headless|lighthouse|pingdom|uptime|curl|wget|python|java/|okhttp|"
			+ "postman|insomnia|go-http|axios|node", Pattern.CASE_INSENSITIVE);
	private static final Pattern TABLET = Pattern.compile("ipad|tablet|android(?!.*mobi)", Pattern.CASE_INSENSITIVE);
	private static final Pattern PHONE = Pattern.compile("mobi|iphone|android", Pattern.CASE_INSENSITIVE);

	public enum EventType {
		PAGINA_VISTA,
		PRODUTO_VISTO,
		CHECKOUT_ABERTO,
		/** A pagina continua aberta. So atualiza quem esta online; nao vira linha. */
		SINAL_DE_VIDA
	}

	public record Event(UUID visitorId, EventType type, String path, String productSlug, String referrer,
			String utmSource, String utmMedium, String utmCampaign, String utmContent, String utmTerm) {

		Attribution attribution() {
			return Attribution.of(utmSource, utmMedium, utmCampaign, utmContent, utmTerm, Attribution.host(referrer));
		}

		/** A pagina foi aberta por um link com UTM. */
		boolean hasCampaign() {
			return Stream.of(utmSource, utmMedium, utmCampaign, utmContent, utmTerm)
					.anyMatch(value -> Attribution.clean(value, 255) != null);
		}
	}

	private final JdbcClient jdbc;
	private final DatabaseLock lock;
	private final TrackingProperties properties;
	private final Clock clock;

	public TrackingService(JdbcClient jdbc, DatabaseLock lock, TrackingProperties properties, Clock clock) {
		this.jdbc = jdbc;
		this.lock = lock;
		this.properties = properties;
		this.clock = clock;
	}

	static boolean isBot(String userAgent) {
		return userAgent == null || userAgent.isBlank() || BOT.matcher(userAgent).find();
	}

	static String device(String userAgent) {
		if (TABLET.matcher(userAgent).find()) {
			return "TABLET";
		}
		return PHONE.matcher(userAgent).find() ? "CELULAR" : "COMPUTADOR";
	}

	@Transactional
	public void record(Event event, String userAgent) {
		if (isBot(userAgent)) {
			return;
		}
		Timestamp now = Timestamp.from(clock.instant());
		// Dois avisos do mesmo navegador ao mesmo tempo nao podem abrir duas visitas.
		lock.acquire("visitor:" + event.visitorId());
		UUID session = currentSession(event).orElseGet(() -> open(event, userAgent, now));
		jdbc.sql("update site_sessions set last_seen_at = :now where id = :id")
				.param("now", now).param("id", session).update();
		if (event.type() == EventType.SINAL_DE_VIDA) {
			return;
		}
		jdbc.sql("""
				insert into site_events (session_id, visitor_id, type, path, product_slug, created_at)
				values (:session, :visitor, :type, :path, :product, :now)""")
				.param("session", session)
				.param("visitor", event.visitorId())
				.param("type", event.type().name())
				.param("path", Attribution.path(event.path()))
				.param("product", Attribution.clean(event.productSlug(), 80))
				.param("now", now)
				.update();
	}

	/** Uma campanha nova na URL abre outra visita, mesmo dentro do prazo. */
	private Optional<UUID> currentSession(Event event) {
		Attribution link = event.attribution();
		return jdbc.sql("""
				select id from site_sessions
				where visitor_id = :visitor and last_seen_at > :since
				and (not :campaign or (utm_source, utm_medium, utm_campaign, utm_content, utm_term) is not distinct from
					(cast(:source as varchar), cast(:medium as varchar), cast(:name as varchar), cast(:content as varchar), cast(:term as varchar)))
				order by last_seen_at desc limit 1""")
				.param("visitor", event.visitorId())
				.param("since", Timestamp.from(clock.instant().minus(properties.sessionWindow())))
				.param("campaign", event.hasCampaign())
				.param("source", link.source())
				.param("medium", link.medium())
				.param("name", link.campaign())
				.param("content", link.content())
				.param("term", link.term())
				.query(UUID.class).optional();
	}

	private UUID open(Event event, String userAgent, Timestamp now) {
		UUID id = UUID.randomUUID();
		Attribution attribution = event.attribution();
		jdbc.sql("""
				insert into site_sessions (id, visitor_id, utm_source, utm_medium, utm_campaign, utm_content, utm_term, channel, referrer_host,
					landing_path, device, started_at, last_seen_at)
				values (:id, :visitor, :source, :medium, :campaign, :content, :term, :channel, :host, :path, :device, :now, :now)""")
				.param("id", id)
				.param("visitor", event.visitorId())
				.param("source", attribution.source())
				.param("medium", attribution.medium())
				.param("campaign", attribution.campaign())
				.param("content", attribution.content())
				.param("term", attribution.term())
				.param("channel", attribution.channel().name())
				.param("host", Attribution.host(event.referrer()))
				.param("path", Attribution.path(event.path()))
				.param("device", device(userAgent))
				.param("now", now)
				.update();
		return id;
	}

	/** A venda e da ultima origem conhecida em 30 dias; "direto" so quando nao houve outra. */
	@Transactional(readOnly = true)
	public Attribution attributionOf(UUID visitorId) {
		if (visitorId == null) {
			return Attribution.DIRECT;
		}
		return jdbc.sql("""
				select utm_source, utm_medium, utm_campaign, utm_content, utm_term from site_sessions
				where visitor_id = :visitor and started_at > :since
				order by (utm_source = 'direto'), started_at desc limit 1""")
				.param("visitor", visitorId)
				.param("since", Timestamp.from(clock.instant().minus(Duration.ofDays(30))))
				.query((row, index) -> new Attribution(row.getString(1), row.getString(2), row.getString(3),
						row.getString(4), row.getString(5)))
				.optional().orElse(Attribution.DIRECT);
	}

	@Scheduled(cron = "0 30 3 * * *", zone = "America/Sao_Paulo")
	@Transactional
	void deleteOld() {
		if (properties.retentionDays() <= 0) {
			return;
		}
		Instant limit = clock.instant().minus(Duration.ofDays(properties.retentionDays()));
		int deleted = jdbc.sql("delete from site_sessions where last_seen_at < :limit")
				.param("limit", Timestamp.from(limit)).update();
		LOGGER.info("[visitas] {} visitas antigas apagadas", deleted);
	}
}
