package online.sementinha.backend.shared;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;

public final class Money {

	private Money() {
	}

	/** 1990 -> "R$ 19,90". */
	public static String format(long cents) {
		return "R$ " + new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(Locale.of("pt", "BR")))
				.format(BigDecimal.valueOf(cents, 2));
	}
}
