package online.sementinha.backend.catalog;

import java.time.Instant;
import java.time.ZonedDateTime;

import online.sementinha.backend.SementinhaApplication;

/** De quanto em quanto tempo o Pix Automatico cobra. */
public enum BillingFrequency {
	MENSAL(1, "MONTHLY"),
	TRIMESTRAL(3, "QUARTERLY"),
	SEMESTRAL(6, "SEMIANNUALLY"),
	ANUAL(12, "ANNUALLY");

	private final int months;
	private final String wooviName;

	BillingFrequency(int months, String wooviName) {
		this.months = months;
		this.wooviName = wooviName;
	}

	/** O fim de um periodo que comeca em {@code start}, no calendario de Sao Paulo. */
	public Instant after(Instant start) {
		return ZonedDateTime.ofInstant(start, SementinhaApplication.ZONE).plusMonths(months).toInstant();
	}

	public String wooviName() {
		return wooviName;
	}
}
