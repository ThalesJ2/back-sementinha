package online.sementinha.backend.tracking;

import java.net.URI;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** De onde a pessoa veio. A origem nunca e nula. */
public record Attribution(String source, String medium, String campaign, String content, String term) {

	public static final Attribution DIRECT = new Attribution("direto", null, null, null, null);

	/** Apelido -> nome. Assim "ig", "insta" e l.instagram.com somam na mesma linha do relatorio. */
	private static final Map<String, String> NAMES = Map.ofEntries(
			Map.entry("tiktok", "tiktok"), Map.entry("tt", "tiktok"),
			Map.entry("instagram", "instagram"), Map.entry("insta", "instagram"), Map.entry("ig", "instagram"),
			Map.entry("facebook", "facebook"), Map.entry("fb", "facebook"), Map.entry("meta", "facebook"),
			Map.entry("youtube", "youtube"), Map.entry("youtu", "youtube"), Map.entry("yt", "youtube"),
			Map.entry("pinterest", "pinterest"), Map.entry("kwai", "kwai"),
			Map.entry("whatsapp", "whatsapp"), Map.entry("wa", "whatsapp"), Map.entry("zap", "whatsapp"),
			Map.entry("telegram", "telegram"), Map.entry("tg", "telegram"),
			Map.entry("google", "google"), Map.entry("bing", "bing"));
	private static final Set<String> SOCIAL = Set.of("tiktok", "instagram", "facebook", "youtube", "pinterest", "kwai");
	private static final Set<String> SEARCH = Set.of("google", "bing");
	private static final Set<String> MESSAGE = Set.of("whatsapp", "telegram", "sms");
	private static final Set<String> EMAIL = Set.of("email", "e-mail", "newsletter");
	private static final Set<String> PAID = Set.of("cpc", "cpm", "cpa", "cpv", "ppc", "paid", "paid_social", "ads", "ad",
			"pago", "patrocinado", "anuncio");
	private static final Set<String> REFERRAL = Set.of("referral", "affiliate", "afiliado", "parceiro", "indicacao");

	/** Sem utm_source, o dominio de quem indicou ja diz a origem. */
	public static Attribution of(String source, String medium, String campaign, String content, String term,
			String referrerHost) {
		String name = lower(clean(source, 100));
		return new Attribution(name == null ? fromReferrer(referrerHost) : NAMES.getOrDefault(name, name),
				lower(clean(medium, 100)), clean(campaign, 255), clean(content, 255), clean(term, 255));
	}

	/** A regra vale na hora da visita: mudar aqui nao muda as visitas ja gravadas. */
	public Channel channel() {
		if (DIRECT.source().equals(source)) {
			return Channel.DIRETO;
		}
		String way = medium == null ? "" : medium;
		if (EMAIL.contains(source) || EMAIL.contains(way)) {
			return Channel.EMAIL;
		}
		if (MESSAGE.contains(source) || MESSAGE.contains(way)) {
			return Channel.MENSAGEM;
		}
		boolean paid = PAID.contains(way);
		if (SOCIAL.contains(source)) {
			return paid ? Channel.REDE_SOCIAL_PAGA : Channel.REDE_SOCIAL_ORGANICA;
		}
		if (SEARCH.contains(source)) {
			return paid ? Channel.BUSCA_PAGA : Channel.BUSCA_ORGANICA;
		}
		// Sem UTM, a origem de quem veio de outro site e o proprio dominio.
		return REFERRAL.contains(way) || way.isEmpty() && source.contains(".") ? Channel.INDICACAO : Channel.OUTROS;
	}

	private static String lower(String value) {
		return value == null ? null : value.toLowerCase(Locale.ROOT);
	}

	private static String fromReferrer(String host) {
		if (host == null) {
			return DIRECT.source();
		}
		for (String label : host.split("\\.")) {
			// Rotulo curto (t, wa, ig) aparece em dominio que nao tem nada com a rede.
			if (label.length() > 3 && NAMES.containsKey(label)) {
				return NAMES.get(label);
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
