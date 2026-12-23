package online.sementinha.backend.drawings;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param dailyDownloads   arquivos pagos que uma conta baixa por dia; cada desenho sao 3
 * @param offlineTolerance quanto tempo o aplicativo pode ficar sem conferir a assinatura
 */
@ConfigurationProperties("sementinha.drawings")
public record DrawingProperties(int dailyDownloads, Duration offlineTolerance) {
}
