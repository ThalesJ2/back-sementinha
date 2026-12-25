package online.sementinha.backend.downloads;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;

/**
 * @param linkTtl    quanto tempo um link de download funciona
 * @param dailyLimit quantas vezes uma compra baixa o arquivo por dia
 * @param maxSize    tamanho maximo do ZIP; o painel avisa antes de enviar (MAXIMO_ZIP em painel.js)
 */
@ConfigurationProperties("sementinha.downloads")
public record DownloadProperties(Duration linkTtl, int dailyLimit, DataSize maxSize) {
}
