package online.sementinha.backend.sales;

public enum OrderStatus {
	/** Pix gerado, esperando o pagamento. */
	PENDENTE,
	PAGO,
	/** O prazo passou sem pagamento. */
	EXPIRADO,
	/** A pessoa recusou o Pix Automatico no banco. */
	CANCELADO,
	/** A Woovi nao gerou a cobranca. */
	FALHOU
}
