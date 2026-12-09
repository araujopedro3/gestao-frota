package br.com.gestaofrota.anexos.infraestrutura;

import br.com.gestaofrota.anexos.aplicacao.ArmazenamentoDeArquivos;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

/**
 * Lê DRIVE_CLIENT_ID, DRIVE_CLIENT_SECRET e DRIVE_REFRESH_TOKEN. Sem as três, os anexos ficam desligados (a tela
 * explica) e o resto do sistema funciona normalmente. Os segredos nunca vão para os logs. Os endereços do Google só
 * mudam no teste local de ponta a ponta (um "Google" falso na máquina); em produção, não se configuram.
 */
@Configuration
class ConfigAnexos {

    private static final Logger LOG = LoggerFactory.getLogger(ConfigAnexos.class);

    @Bean
    ArmazenamentoDeArquivos armazenamentoDeArquivos(@Value("${app.anexos.drive-client-id:}") String clientId,
                                                    @Value("${app.anexos.drive-client-secret:}") String segredo,
                                                    @Value("${app.anexos.drive-refresh-token:}") String refresh,
                                                    @Value("${app.anexos.endereco-token:https://oauth2.googleapis.com/token}")
                                                    String enderecoToken,
                                                    @Value("${app.anexos.endereco-api:https://www.googleapis.com/drive/v3/}")
                                                    String enderecoApi,
                                                    @Value("${app.anexos.endereco-envio:https://www.googleapis.com/upload/drive/v3/}")
                                                    String enderecoEnvio,
                                                    JsonMapper json, Clock relogio) {
        if (clientId.isBlank() || segredo.isBlank() || refresh.isBlank()) {
            LOG.info("Anexos desligados: DRIVE_CLIENT_ID, DRIVE_CLIENT_SECRET e DRIVE_REFRESH_TOKEN não configuradas.");
            return ArmazenamentoDeArquivos.DESLIGADO;
        }
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NEVER).build();
        return new GoogleDrive(http, json, clientId.trim(), segredo.trim(), refresh.trim(),
            URI.create(enderecoToken), enderecoApi, enderecoEnvio, relogio);
    }
}
