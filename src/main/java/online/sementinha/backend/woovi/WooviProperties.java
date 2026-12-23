package online.sementinha.backend.woovi;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("sementinha.woovi")
public record WooviProperties(String baseUrl, String appId, boolean simulated, String webhookPublicKey) {

	public enum Mode {
		SIMULADO, TESTE, PRODUCAO, NAO_CONFIGURADO
	}

	public WooviProperties {
		baseUrl = baseUrl == null ? "" : baseUrl.strip().replaceAll("/+$", "");
		appId = appId == null ? "" : appId.strip();
		if (simulated && !appId.isEmpty()) {
			throw new IllegalStateException("WOOVI_SIMULATED=true com WOOVI_APP_ID preenchido: escolha um dos dois");
		}
		if (webhookPublicKey == null || webhookPublicKey.isBlank()) {
			throw new IllegalStateException("Sem a chave publica da Woovi qualquer um poderia avisar um pagamento falso");
		}
	}

	public Mode mode() {
		if (simulated) {
			return Mode.SIMULADO;
		}
		if (appId.isEmpty() || baseUrl.isEmpty()) {
			return Mode.NAO_CONFIGURADO;
		}
		return baseUrl.contains("sandbox") ? Mode.TESTE : Mode.PRODUCAO;
	}

	/** Um record imprime tudo; este nao pode mostrar o AppID no log. */
	@Override
	public String toString() {
		return "WooviProperties[baseUrl=" + baseUrl + ", mode=" + mode() + "]";
	}
}
