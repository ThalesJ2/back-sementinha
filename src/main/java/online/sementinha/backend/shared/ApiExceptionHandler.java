package online.sementinha.backend.shared;

import java.util.List;
import java.util.Map;

import jakarta.validation.ConstraintViolationException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

/** Todo erro sai como {@code application/problem+json} com o campo {@code code}. */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ApiExceptionHandler {

	private static final Logger LOGGER = LoggerFactory.getLogger(ApiExceptionHandler.class);

	@ExceptionHandler
	ProblemDetail application(ApiException exception) {
		return problem(exception.status(), exception.code(), exception.getMessage());
	}

	@ExceptionHandler
	ProblemDetail validation(MethodArgumentNotValidException exception) {
		ProblemDetail detail = problem(HttpStatus.BAD_REQUEST, "DADOS_INVALIDOS", "Confira os campos informados.");
		List<Map<String, String>> errors = exception.getBindingResult().getFieldErrors().stream()
				.map(error -> Map.of("field", error.getField(), "message", String.valueOf(error.getDefaultMessage())))
				.toList();
		detail.setProperty("errors", errors);
		return detail;
	}

	@ExceptionHandler({ HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class,
			ConstraintViolationException.class })
	ProblemDetail unreadable(Exception exception) {
		return problem(HttpStatus.BAD_REQUEST, "DADOS_INVALIDOS", "O pedido tem um campo com formato inválido.");
	}

	@ExceptionHandler
	ProblemDetail tooLarge(MaxUploadSizeExceededException exception) {
		return problem(HttpStatus.CONTENT_TOO_LARGE, "ARQUIVO_GRANDE", "Cada arquivo pode ter até 2 MB.");
	}

	@ExceptionHandler
	ProblemDetail integrity(DataIntegrityViolationException exception) {
		LOGGER.warn("Conflito no banco: {}", exception.getMostSpecificCause().getClass().getSimpleName());
		return problem(HttpStatus.CONFLICT, "CONFLITO", "Esse registro já existe ou está em uso.");
	}

	private static ProblemDetail problem(HttpStatus status, String code, String message) {
		ProblemDetail detail = ProblemDetail.forStatusAndDetail(status, message);
		detail.setProperty("code", code);
		return detail;
	}
}
