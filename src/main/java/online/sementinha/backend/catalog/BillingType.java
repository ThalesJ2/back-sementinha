package online.sementinha.backend.catalog;

public enum BillingType {
	/** Pagamento unico: um Pix. */
	AVULSO,
	/** Pix Automatico: o banco debita sozinho a cada periodo. */
	ASSINATURA
}
