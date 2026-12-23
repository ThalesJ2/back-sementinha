package online.sementinha.backend;

import java.time.Clock;
import java.time.ZoneId;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
public class SementinhaApplication {

	/** Os dias dos relatorios e os periodos da assinatura seguem o horario de Brasilia. */
	public static final ZoneId ZONE = ZoneId.of("America/Sao_Paulo");

	public static void main(String[] args) {
		SpringApplication.run(SementinhaApplication.class, args);
	}

	@Bean
	Clock clock() {
		return Clock.system(ZONE);
	}
}
