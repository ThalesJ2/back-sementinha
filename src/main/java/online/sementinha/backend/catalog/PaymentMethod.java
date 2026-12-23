package online.sementinha.backend.catalog;

public enum PaymentMethod {
	/** Um Pix so. No plano, paga um periodo e nao renova. */
	PIX,
	/** Pix Automatico: o banco cobra sozinho a cada periodo. */
	PIX_AUTOMATICO
}
