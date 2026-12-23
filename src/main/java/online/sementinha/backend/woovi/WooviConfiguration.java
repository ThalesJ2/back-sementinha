package online.sementinha.backend.woovi;

import java.time.Clock;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class WooviConfiguration {

	private static final Logger LOGGER = LoggerFactory.getLogger(WooviConfiguration.class);

	@Bean
	WooviGateway wooviGateway(WooviProperties properties, Clock clock) {
		if (properties.simulated()) {
			LOGGER.warn("[woovi] MODO SIMULADO: nenhum Pix e de verdade e qualquer pedido pode ser marcado como pago");
			return new SimulatedWooviGateway();
		}
		LOGGER.info("[woovi] modo {}", properties.mode());
		return new HttpWooviGateway(properties, clock);
	}

	@Bean
	WebhookSignature webhookSignature(WooviProperties properties) {
		return new WebhookSignature(properties.webhookPublicKey());
	}
}
