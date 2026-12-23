package online.sementinha.backend.catalog;

public enum ProductStatus {
	/** Aparece nas rotas publicas e pode ser comprado. */
	ATIVO,
	/** So no painel. Quem ja comprou continua com acesso. */
	INATIVO
}
