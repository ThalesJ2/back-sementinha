package online.sementinha.backend.tracking;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class AttributionTest {

	@ParameterizedTest
	@CsvSource(nullValues = "-", value = {
			"IG, perfil, -, instagram, REDE_SOCIAL_ORGANICA",
			"tiktok, ADS, -, tiktok, REDE_SOCIAL_PAGA",
			"google, cpc, -, google, BUSCA_PAGA",
			"zap, -, -, whatsapp, MENSAGEM",
			"escola, email, -, escola, EMAIL",
			"igreja, parceiro, -, igreja, INDICACAO",
			"panfleto, -, -, panfleto, OUTROS",
			"-, -, https://l.instagram.com/x, instagram, REDE_SOCIAL_ORGANICA",
			"-, -, https://youtu.be/x, youtube, REDE_SOCIAL_ORGANICA",
			"-, -, https://www.google.com.br/, google, BUSCA_ORGANICA",
			"-, -, https://ig.com.br/noticia, ig.com.br, INDICACAO",
			"-, -, -, direto, DIRETO" })
	void origemECanal(String source, String medium, String referrer, String expected, Channel channel) {
		Attribution attribution = Attribution.of(source, medium, null, null, null, Attribution.host(referrer));
		assertThat(attribution.source()).isEqualTo(expected);
		assertThat(attribution.channel()).isEqualTo(channel);
	}

	@Test
	void valorEstranhoViraNulo() {
		Attribution attribution = Attribution.of("youtube", "\u0000", "x".repeat(256), "  ", " Ep1 ", null);
		assertThat(attribution).isEqualTo(new Attribution("youtube", null, null, null, "Ep1"));
	}
}
