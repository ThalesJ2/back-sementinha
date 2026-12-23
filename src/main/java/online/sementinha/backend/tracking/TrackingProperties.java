package online.sementinha.backend.tracking;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param sessionWindow parado por mais que isso, a volta conta como outra visita
 * @param onlineWindow  sinal mais novo que isso = esta no site agora
 * @param retentionDays visitas mais antigas sao apagadas
 */
@ConfigurationProperties("sementinha.tracking")
public record TrackingProperties(Duration sessionWindow, Duration onlineWindow, int retentionDays) {
}
