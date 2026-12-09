package br.com.gestaofrota.usuarios;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.gestaofrota.PostgresTeste;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;

/**
 * Fase 9, revisão de segurança (SEGURANCA.md §5): o IP que o limite de tentativas usa não pode ser inventado pelo
 * cliente. No Render, o proxy ACRESCENTA o IP real ao fim do X-Forwarded-For; o que o cliente mandou fica à
 * esquerda. Com {@code server.forward-headers-strategy=native}, o Tomcat lê da direita para a esquerda e para no
 * primeiro endereço que não é de proxy interno.
 *
 * <p>Precisa do Tomcat de verdade (porta aleatória): o MockMvc não passa pela válvula que lê o cabeçalho. Aqui a
 * conexão vem de 127.0.0.1, que o Tomcat trata como proxy interno, como faria com o proxy do Render (rede 10.x).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "server.forward-headers-strategy=native")
@Import(PostgresTeste.class)
class IpRealAtrasDoProxyTest {

    @LocalServerPort int porta;
    private final HttpClient cliente = HttpClient.newHttpClient();

    private int login(String email, String xForwardedFor) throws Exception {
        String corpo = "{\"email\":\"" + email + "\",\"senha\":\"senha-errada-123\",\"dispositivo\":{\"identificador\":\""
            + UUID.randomUUID() + "\",\"nome\":\"Teste\",\"plataforma\":\"ANDROID\"}}";
        var pedido = HttpRequest.newBuilder(URI.create("http://localhost:" + porta + "/api/auth/login"))
            .header("Content-Type", "application/json").header("X-Forwarded-For", xForwardedFor)
            .POST(HttpRequest.BodyPublishers.ofString(corpo)).build();
        return cliente.send(pedido, HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    @Test
    void trocarOIpInventadoNaoEscapaDoLimite() throws Exception {
        String email = "alvo-" + UUID.randomUUID() + "@teste.com";
        // Cada tentativa inventa um IP diferente; o proxy acrescenta sempre o mesmo IP real (200.10.0.1).
        for (int i = 1; i <= 5; i++) {
            assertThat(login(email, "6.6.6." + i + ", 200.10.0.1")).isEqualTo(401);
        }
        assertThat(login(email, "6.6.6.99, 200.10.0.1")).as("6ª tentativa, mesmo IP real").isEqualTo(429);
    }

    @Test
    void outroIpRealNaoFicaBloqueadoPeloVizinho() throws Exception {
        String email = "alvo-" + UUID.randomUUID() + "@teste.com";
        for (int i = 0; i < 5; i++) {
            login(email, "200.20.0.1");
        }
        assertThat(login(email, "200.20.0.1")).isEqualTo(429);
        assertThat(login(email, "200.20.0.2")).as("outra pessoa, outro IP real").isEqualTo(401);
    }
}
