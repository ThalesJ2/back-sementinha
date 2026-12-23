package online.sementinha.backend.shared;

import org.springframework.http.HttpStatus;

/** Erro esperado: vira a resposta HTTP com {@code code} fixo (para o front) e a mensagem (para a pessoa). */
public class ApiException extends RuntimeException {

	private final HttpStatus status;
	private final String code;

	public ApiException(HttpStatus status, String code, String message) {
		super(message);
		this.status = status;
		this.code = code;
	}

	public static ApiException notFound(String message) {
		return new ApiException(HttpStatus.NOT_FOUND, "NAO_ENCONTRADO", message);
	}

	public static ApiException conflict(String code, String message) {
		return new ApiException(HttpStatus.CONFLICT, code, message);
	}

	public static ApiException invalid(String message) {
		return new ApiException(HttpStatus.BAD_REQUEST, "DADOS_INVALIDOS", message);
	}

	public HttpStatus status() {
		return status;
	}

	public String code() {
		return code;
	}
}
