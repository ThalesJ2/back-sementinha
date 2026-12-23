package online.sementinha.backend.shared;

/** CPF com os digitos verificadores conferidos. */
public final class Cpf {

	private Cpf() {
	}

	/** Os 11 digitos, ou null quando nao veio nada. CPF errado: 400. */
	public static String parse(String value) {
		if (value == null || value.isBlank()) {
			return null;
		}
		String digits = value.replaceAll("[.\\-\\s]", "");
		if (!isValid(digits)) {
			throw ApiException.invalid("CPF inválido.");
		}
		return digits;
	}

	static boolean isValid(String digits) {
		if (!digits.matches("\\d{11}") || digits.chars().distinct().count() == 1) {
			return false;
		}
		return checkDigit(digits, 9) == digits.charAt(9) - '0' && checkDigit(digits, 10) == digits.charAt(10) - '0';
	}

	private static int checkDigit(String digits, int length) {
		int sum = 0;
		for (int i = 0; i < length; i++) {
			sum += (digits.charAt(i) - '0') * (length + 1 - i);
		}
		int rest = sum * 10 % 11;
		return rest == 10 ? 0 : rest;
	}

	/** ***.456.789-** : da para conferir com a pessoa sem expor o numero todo. */
	public static String mask(String digits) {
		return digits == null ? null : "***." + digits.substring(3, 6) + '.' + digits.substring(6, 9) + "-**";
	}
}
