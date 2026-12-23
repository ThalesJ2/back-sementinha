package online.sementinha.backend.tracking;

import java.net.URI;
import java.util.Locale;
import java.util.Map;

/** De onde a pessoa veio. A origem nunca e nula. */
public record Attribution(String source, String medium, String campaign) {

	public static final Attribution DIRECT = new Attribution("direto", null, null);

	/** Sem UTM, o dominio de quem indicou ja diz a origem. */
	private static final Map<String, String> KNOWN_SITES = Map.of(
			"tiktok", "tiktok", "instagram", "instagram", "facebook", "facebook", "youtube", "youtube",
			"google", "google", "bing", "bing", "whatsapp", "whatsapp", "pinterest", "pinterest", "kwai", "kwai");

	public static Attribution of(String source, String medium, String campaign, String referrerHost) {
		String cleanSource = clean(source, 100);
		if (cleanSource == null) {
			cleanSource = fromReferrer(referrerHost);
		}
		String cleanMedium = clean(medium, 100);
		return new Attribution(cleanSource.toLowerCase(Locale.ROOT),
				cleanMedium == null ? null : cleanMedium.toLowerCase(Locale.ROOT), clean(campaign, 255));
	}

	private static String fromReferrer(String host) {
		if (host == null) {
			return DIRECT.source();
		}
		for (String label : host.split("\\.")) {
			if (KNOWN_SITES.containsKey(label)) {
				return KNOWN_SITES.get(label);
			}
		}
		return host.length() > 100 ? DIRECT.source() : host;
	}

	/** So o dominio de quem indicou: o endereco completo pode ter dado pessoal. */
	static String host(String referrer) {
		try {
			String host = referrer == null ? null : URI.create(referrer.strip()).getHost();
			return host == null || host.length() > 255 ? null : host.toLowerCase(Locale.ROOT);
		}
		catch (IllegalArgumentException notAnAddress) {
			return null;
		}
	}

	/** So o caminho, sem o que vem depois de ? ou #. */
	static String path(String value) {
		String path = value == null ? null : clean(value.split("[?#]", 2)[0], 255);
		return path != null && path.startsWith("/") ? path : null;
	}

	/** Valor estranho vira nulo; a visita nunca e recusada por causa dele. */
	static String clean(String value, int maximum) {
		if (value == null) {
			return null;
		}
		String clean = value.strip();
		return clean.isEmpty() || clean.length() > maximum || clean.chars().anyMatch(Character::isISOControl)
				? null : clean;
	}
}
