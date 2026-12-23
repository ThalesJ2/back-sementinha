package online.sementinha.backend.sales;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param chargeTtl               prazo para pagar o Pix avulso
 * @param subscriptionApprovalTtl prazo para aprovar o Pix Automatico no banco
 * @param gracePeriod             acesso depois do vencimento, enquanto o banco tenta de novo
 */
@ConfigurationProperties("sementinha.checkout")
public record CheckoutProperties(Duration chargeTtl, Duration subscriptionApprovalTtl, Duration gracePeriod) {
}
