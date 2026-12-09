package br.com.gestaofrota.anexos.infraestrutura;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * O cliente do Drive contra um servidor HTTP local que faz o papel do Google: confere o formato dos pedidos (token,
 * busca e criação da pasta, envio multipart, leitura), o reaproveitamento do token e a renovação depois de um 401.
 * O Drive de verdade só é testado depois que o dono configurar as credenciais (docs/ANEXOS-DRIVE.md).
 */
class GoogleDriveTest {

    record Pedido(String metodo, String caminho, String consulta, Map<String, List<String>> cabecalhos, byte[] corpo) {
        String autorizacao() {
            return cabecalhos.getOrDefault("Authorization", List.of("")).getFirst();
        }
    }

    HttpServer servidor;
    final List<Pedido> pedidos = new CopyOnWriteArrayList<>();
    final AtomicInteger tokens = new AtomicInteger();
    volatile boolean pastaExiste;
    volatile int recusarProximoComo401;
    GoogleDrive drive;

    @BeforeEach
    void subir() throws IOException {
        servidor = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        servidor.createContext("/", this::responder);
        servidor.start();
        String base = "http://127.0.0.1:" + servidor.getAddress().getPort();
        drive = new GoogleDrive(HttpClient.newHttpClient(), JsonMapper.builder().build(), "cliente-1", "segredo-2",
            "refresh-3", URI.create(base + "/token"), base + "/drive/v3/", base + "/upload/drive/v3/",
            Clock.fixed(Instant.parse("2026-12-09T12:00:00Z"), ZoneOffset.UTC));
    }

    @AfterEach
    void parar() {
        servidor.stop(0);
    }

    private void responder(HttpExchange t) throws IOException {
        byte[] corpo = t.getRequestBody().readAllBytes();
        String caminho = t.getRequestURI().getPath();
        String consulta = t.getRequestURI().getRawQuery() == null ? ""
            : URLDecoder.decode(t.getRequestURI().getRawQuery(), StandardCharsets.UTF_8);
        pedidos.add(new Pedido(t.getRequestMethod(), caminho, consulta, Map.copyOf(t.getRequestHeaders()), corpo));
        if (caminho.equals("/token")) {
            int n = tokens.incrementAndGet();
            json(t, 200, "{\"access_token\":\"acesso-" + n + "\",\"expires_in\":3599,\"token_type\":\"Bearer\"}");
            return;
        }
        if (recusarProximoComo401 > 0) {
            recusarProximoComo401--;
            json(t, 401, "{\"error\":{\"status\":\"UNAUTHENTICATED\"}}");
            return;
        }
        if (caminho.equals("/drive/v3/files") && t.getRequestMethod().equals("GET")) {
            json(t, 200, pastaExiste ? "{\"files\":[{\"id\":\"pasta-velha\"}]}" : "{\"files\":[]}");
        } else if (caminho.equals("/drive/v3/files") && t.getRequestMethod().equals("POST")) {
            json(t, 200, "{\"id\":\"pasta-nova\"}");
        } else if (caminho.equals("/upload/drive/v3/files")) {
            json(t, 200, "{\"id\":\"arquivo-" + pedidos.size() + "\"}");
        } else if (caminho.equals("/drive/v3/files/arq_1-x")) {
            byte[] b = "conteúdo".getBytes(StandardCharsets.UTF_8);
            t.sendResponseHeaders(200, b.length);
            t.getResponseBody().write(b);
            t.close();
        } else {
            json(t, 404, "{\"error\":{\"status\":\"NOT_FOUND\"}}");
        }
    }

    private static void json(HttpExchange t, int status, String corpo) throws IOException {
        byte[] b = corpo.getBytes(StandardCharsets.UTF_8);
        t.getResponseHeaders().add("Content-Type", "application/json");
        t.sendResponseHeaders(status, b.length);
        t.getResponseBody().write(b);
        t.close();
    }

    @Test
    void criaAPastaUmaVezEnviaMultipartEReaproveitaOToken() throws Exception {
        byte[] foto = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 1, 2, 3};
        String id1 = drive.guardar("2026-12-09 despesa a.jpg", "image/jpeg", foto, Map.of("viagemId", "v-1"));
        String id2 = drive.guardar("2026-12-09 despesa b.jpg", "image/jpeg", foto, Map.of("viagemId", "v-1"));
        assertThat(id1).startsWith("arquivo-");
        assertThat(id2).startsWith("arquivo-").isNotEqualTo(id1);
        assertThat(tokens.get()).isEqualTo(1);                                  // um token para tudo

        Pedido token = pedidos.getFirst();
        String form = new String(token.corpo(), StandardCharsets.UTF_8);
        assertThat(form).contains("grant_type=refresh_token", "client_id=cliente-1", "client_secret=segredo-2",
            "refresh_token=refresh-3");

        Pedido busca = pedidos.get(1);
        assertThat(busca.consulta()).contains("name = '" + GoogleDrive.PASTA + "'",
            "mimeType = 'application/vnd.google-apps.folder'", "trashed = false");
        assertThat(busca.autorizacao()).isEqualTo("Bearer acesso-1");
        assertThat(pedidos.stream().filter(p -> p.metodo().equals("POST") && p.caminho().equals("/drive/v3/files")))
            .hasSize(1);                                                         // pasta criada só uma vez

        Pedido envio = pedidos.stream().filter(p -> p.caminho().startsWith("/upload")).findFirst().orElseThrow();
        assertThat(envio.consulta()).contains("uploadType=multipart");
        String tipo = envio.cabecalhos().get("Content-type").getFirst();
        assertThat(tipo).startsWith("multipart/related; boundary=");
        String corpo = new String(envio.corpo(), StandardCharsets.ISO_8859_1);
        assertThat(corpo).contains("\"parents\":[\"pasta-nova\"]", "\"mimeType\":\"image/jpeg\"",
            "\"appProperties\":{\"viagemId\":\"v-1\"}", "Content-Type: image/jpeg");
        assertThat(envio.corpo()).containsSubsequence(foto);
    }

    @Test
    void usaAPastaQueJaExisteELeOArquivo() throws Exception {
        pastaExiste = true;
        drive.guardar("x.pdf", "application/pdf", "%PDF-1".getBytes(StandardCharsets.US_ASCII), Map.of());
        String envio = new String(pedidos.getLast().corpo(), StandardCharsets.UTF_8);
        assertThat(envio).contains("\"parents\":[\"pasta-velha\"]");
        assertThat(new String(drive.ler("arq_1-x"), StandardCharsets.UTF_8)).isEqualTo("conteúdo");
        // Identificador estranho nem sai do servidor (não vira outro caminho da API).
        assertThatThrownBy(() -> drive.ler("../about")).isInstanceOf(IOException.class);
        assertThatThrownBy(() -> drive.ler("nao-existe")).isInstanceOf(IOException.class)
            .hasMessageContaining("HTTP 404");
    }

    @Test
    void tokenRecusadoUmaVezERenovado() throws Exception {
        pastaExiste = true;
        drive.ler("arq_1-x");
        recusarProximoComo401 = 1;
        assertThat(new String(drive.ler("arq_1-x"), StandardCharsets.UTF_8)).isEqualTo("conteúdo");
        assertThat(tokens.get()).isEqualTo(2);
        assertThat(pedidos.getLast().autorizacao()).isEqualTo("Bearer acesso-2");
    }
}
