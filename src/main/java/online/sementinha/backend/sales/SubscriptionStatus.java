package online.sementinha.backend.sales;

public enum SubscriptionStatus {
	/** Esperando a pessoa aprovar no banco e pagar a primeira parcela. */
	AGUARDANDO_APROVACAO,
	ATIVA,
	/** A parcela nao foi paga; volta a ATIVA se o pagamento entrar. */
	INADIMPLENTE,
	/** Nao cobra mais. O acesso vai ate o fim do periodo ja pago. */
	CANCELADA
}
