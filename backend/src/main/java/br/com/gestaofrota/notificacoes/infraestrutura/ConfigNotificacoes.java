package br.com.gestaofrota.notificacoes.infraestrutura;

import br.com.gestaofrota.notificacoes.aplicacao.CanalPush;
import br.com.gestaofrota.notificacoes.aplicacao.ConfiguracaoPush;
import br.com.gestaofrota.notificacoes.aplicacao.WebPush;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.util.Base64;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Lê as chaves VAPID das variáveis de ambiente (VAPID_PUBLICA, VAPID_PRIVADA, VAPID_CONTATO) e liga o envio
 * periódico. A chave privada nunca vai para o código nem para os logs.
 */
@Configuration
@EnableScheduling
class ConfigNotificacoes {

    private static final Logger LOG = LoggerFactory.getLogger(ConfigNotificacoes.class);

    @Bean
    ConfiguracaoPush configuracaoPush(@Value("${app.push.vapid-publica:}") String publica,
                                      @Value("${app.push.vapid-privada:}") String privada,
                                      @Value("${app.push.contato:}") String contato) {
        if (publica.isBlank() || privada.isBlank() || contato.isBlank()) {
            LOG.info("Notificações push desligadas: VAPID_PUBLICA, VAPID_PRIVADA e VAPID_CONTATO não configuradas.");
            return new ConfiguracaoPush(null);
        }
        try {
            var b64 = Base64.getUrlDecoder();
            return new ConfiguracaoPush(WebPush.Chaves.de(b64.decode(publica.trim()), b64.decode(privada.trim()),
                contato.trim()));
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            // Chave errada não derruba o sistema: só deixa as notificações desligadas, com o motivo no log.
            LOG.error("Notificações push desligadas: as chaves VAPID configuradas não são válidas ({}).",
                e.getClass().getSimpleName());
            return new ConfiguracaoPush(null);
        }
    }

    @Bean
    CanalPush canalPush() {
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NEVER).build();
        return (endpoint, cabecalhos, corpo) -> {
            var pedido = HttpRequest.newBuilder(URI.create(endpoint)).timeout(Duration.ofSeconds(15))
                .POST(HttpRequest.BodyPublishers.ofByteArray(corpo));
            cabecalhos.forEach(pedido::header);
            return http.send(pedido.build(), HttpResponse.BodyHandlers.discarding()).statusCode();
        };
    }
}
