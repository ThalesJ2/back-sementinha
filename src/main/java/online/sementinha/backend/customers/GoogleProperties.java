package online.sementinha.backend.customers;

import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** @param clientIds quem pode pedir o login; vazio = login com Google desligado */
@ConfigurationProperties("sementinha.google")
public record GoogleProperties(List<String> clientIds, String keysUrl) {

	public GoogleProperties {
		clientIds = clientIds == null ? List.of()
				: clientIds.stream().map(String::strip).filter(id -> !id.isEmpty()).toList();
	}
}
