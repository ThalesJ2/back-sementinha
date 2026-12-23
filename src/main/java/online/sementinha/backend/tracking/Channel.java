package online.sementinha.backend.tracking;

/** O tipo de caminho por onde a pessoa chegou, tirado de utm_source e utm_medium. */
public enum Channel {
	REDE_SOCIAL_PAGA,
	REDE_SOCIAL_ORGANICA,
	BUSCA_PAGA,
	BUSCA_ORGANICA,
	EMAIL,
	MENSAGEM,
	/** Outro site ou parceiro que apontou para ca. */
	INDICACAO,
	DIRETO,
	OUTROS
}
