package online.sementinha.backend.woovi;

import online.sementinha.backend.shared.ApiException;

import org.springframework.http.HttpStatus;

/** A Woovi recusou ou nao respondeu. O motivo tecnico fica no log e no pedido, nunca na resposta publica. */
public class WooviException extends ApiException {

	private final String reason;

	public WooviException(String reason) {
		super(HttpStatus.BAD_GATEWAY, "PAGAMENTO_INDISPONIVEL",
				"Não foi possível falar com o banco agora. Tente de novo em instantes.");
		this.reason = reason;
	}

	public String reason() {
		return reason;
	}
}
