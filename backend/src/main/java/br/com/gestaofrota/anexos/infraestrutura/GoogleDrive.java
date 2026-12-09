package br.com.gestaofrota.anexos.infraestrutura;

import br.com.gestaofrota.anexos.aplicacao.ArmazenamentoDeArquivos;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Google Drive da conta A pela API web (v3), sem biblioteca do Google (D-057).
 *
 * <ul>
 *   <li>Acesso: refresh token OAuth da conta A, com o escopo {@code drive.file} (o sistema só enxerga o que ele
 *       mesmo criou). O token de acesso dura cerca de 1 hora e é renovado sozinho; guardá-lo em memória não é estado
 *       importante (depois de reiniciar, pede outro).</li>
 *   <li>Pasta: "Gestão de Frota - anexos" no Meu Drive; procurada pelo nome e criada na primeira vez.</li>
 *   <li>Cada arquivo leva em {@code appProperties} o anexo, a viagem e o lançamento, para dar para reconstruir a
 *       ligação mesmo sem o banco.</li>
 * </ul>
 */
final class GoogleDrive implements ArmazenamentoDeArquivos {

    static final String PASTA = "Gestão de Frota - anexos";
    private static final String TIPO_PASTA = "application/vnd.google-apps.folder";
    private static final Pattern ID_DO_DRIVE = Pattern.compile("[A-Za-z0-9_-]{1,200}");

    private final HttpClient http;
    private final JsonMapper json;
    private final String clientId;
    private final String clientSecret;
    private final String refreshToken;
    private final URI enderecoToken;
    private final String api;
    private final String apiEnvio;
    private final Clock relogio;

    private String tokenDeAcesso;
    private Instant tokenValidoAte = Instant.EPOCH;
    private String pastaId;

    GoogleDrive(HttpClient http, JsonMapper json, String clientId, String clientSecret, String refreshToken,
                URI enderecoToken, String api, String apiEnvio, Clock relogio) {
        this.http = http;
        this.json = json;
        this.clientId = clientId;
        this.clientSecret = clientSecret;
        this.refreshToken = refreshToken;
        this.enderecoToken = enderecoToken;
        this.api = api;
        this.apiEnvio = apiEnvio;
        this.relogio = relogio;
    }

    @Override
    public boolean ativo() {
        return true;
    }

    @Override
    public String guardar(String nome, String tipo, byte[] conteudo, Map<String, String> propriedades)
        throws IOException {
        Map<String, Object> metadados = new LinkedHashMap<>();
        metadados.put("name", nome);
        metadados.put("mimeType", tipo);
        metadados.put("parents", List.of(pasta()));
        metadados.put("appProperties", propriedades);
        String fronteira = "frota-" + UUID.randomUUID();
        var corpo = new ByteArrayOutputStream();
        corpo.writeBytes(("--" + fronteira + "\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n")
            .getBytes(StandardCharsets.UTF_8));
        corpo.writeBytes(json.writeValueAsBytes(metadados));
        corpo.writeBytes(("\r\n--" + fronteira + "\r\nContent-Type: " + tipo + "\r\n\r\n")
            .getBytes(StandardCharsets.UTF_8));
        corpo.writeBytes(conteudo);
        corpo.writeBytes(("\r\n--" + fronteira + "--\r\n").getBytes(StandardCharsets.UTF_8));
        byte[] bytes = corpo.toByteArray();
        JsonNode r = pedirJson(() -> HttpRequest.newBuilder(URI.create(apiEnvio + "files?uploadType=multipart&fields=id"))
            .header("Content-Type", "multipart/related; boundary=" + fronteira)
            .POST(HttpRequest.BodyPublishers.ofByteArray(bytes)), "envio");
        return idDe(r);
    }

    @Override
    public byte[] ler(String arquivoId) throws IOException {
        if (!ID_DO_DRIVE.matcher(arquivoId).matches()) {
            throw new IOException("Identificador do Drive inválido.");
        }
        HttpResponse<byte[]> r = pedir(() -> HttpRequest.newBuilder(URI.create(api + "files/" + arquivoId
            + "?alt=media")).GET());
        exigirSucesso(r, "leitura");
        return r.body();
    }

    /** A pasta dos anexos: procurada pelo nome (só aparecem as que o sistema criou) e criada na primeira vez. */
    private synchronized String pasta() throws IOException {
        if (pastaId != null) {
            return pastaId;
        }
        String consulta = "name = '" + PASTA + "' and mimeType = '" + TIPO_PASTA + "' and trashed = false";
        JsonNode achadas = pedirJson(() -> HttpRequest.newBuilder(URI.create(api + "files?spaces=drive&fields="
            + "files(id)&q=" + URLEncoder.encode(consulta, StandardCharsets.UTF_8))).GET(), "busca da pasta");
        JsonNode arquivos = achadas.path("files");
        if (arquivos.isArray() && !arquivos.isEmpty()) {
            pastaId = idDe(arquivos.get(0));
            return pastaId;
        }
        byte[] nova = json.writeValueAsBytes(Map.of("name", PASTA, "mimeType", TIPO_PASTA));
        pastaId = idDe(pedirJson(() -> HttpRequest.newBuilder(URI.create(api + "files?fields=id"))
            .header("Content-Type", "application/json; charset=UTF-8")
            .POST(HttpRequest.BodyPublishers.ofByteArray(nova)), "criação da pasta"));
        return pastaId;
    }

    private synchronized String token(boolean renovar) throws IOException {
        if (!renovar && tokenDeAcesso != null && relogio.instant().isBefore(tokenValidoAte)) {
            return tokenDeAcesso;
        }
        String form = "grant_type=refresh_token"
            + "&client_id=" + URLEncoder.encode(clientId, StandardCharsets.UTF_8)
            + "&client_secret=" + URLEncoder.encode(clientSecret, StandardCharsets.UTF_8)
            + "&refresh_token=" + URLEncoder.encode(refreshToken, StandardCharsets.UTF_8);
        HttpResponse<byte[]> r = enviar(HttpRequest.newBuilder(enderecoToken).timeout(Duration.ofSeconds(20))
            .header("Content-Type", "application/x-www-form-urlencoded")
            .POST(HttpRequest.BodyPublishers.ofString(form)).build());
        if (r.statusCode() != 200) {
            // O corpo do erro do Google traz só o código (ex.: invalid_grant), nunca o segredo.
            throw new IOException("token recusado (HTTP " + r.statusCode() + ", " + erroDe(r) + ")");
        }
        JsonNode corpo = json.readTree(r.body());
        String acesso = corpo.path("access_token").asString("");
        if (acesso.isEmpty()) {
            throw new IOException("resposta do token sem access_token");
        }
        long segundos = corpo.path("expires_in").asLong(3600);
        tokenDeAcesso = acesso;
        tokenValidoAte = relogio.instant().plusSeconds(Math.max(0, segundos - 60));
        return tokenDeAcesso;
    }

    private interface Pedido {
        HttpRequest.Builder montar();
    }

    /** Faz o pedido com o token; se o Google disser 401 (token revogado ou vencido antes da hora), renova uma vez. */
    private HttpResponse<byte[]> pedir(Pedido pedido) throws IOException {
        HttpResponse<byte[]> r = enviar(pedido.montar().timeout(Duration.ofSeconds(60))
            .header("Authorization", "Bearer " + token(false)).build());
        if (r.statusCode() == 401) {
            r = enviar(pedido.montar().timeout(Duration.ofSeconds(60))
                .header("Authorization", "Bearer " + token(true)).build());
        }
        return r;
    }

    private JsonNode pedirJson(Pedido pedido, String etapa) throws IOException {
        HttpResponse<byte[]> r = pedir(pedido);
        exigirSucesso(r, etapa);
        return json.readTree(r.body());
    }

    private HttpResponse<byte[]> enviar(HttpRequest pedido) throws IOException {
        try {
            return http.send(pedido, HttpResponse.BodyHandlers.ofByteArray());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrompido", e);
        }
    }

    private void exigirSucesso(HttpResponse<byte[]> r, String etapa) throws IOException {
        if (r.statusCode() / 100 != 2) {
            throw new IOException("Drive recusou a " + etapa + " (HTTP " + r.statusCode() + ", " + erroDe(r) + ")");
        }
    }

    private String erroDe(HttpResponse<byte[]> r) {
        try {
            JsonNode e = json.readTree(r.body()).path("error");
            String texto = e.isObject() ? e.path("status").asString(e.path("message").asString("")) : e.asString("");
            return texto.length() > 80 ? texto.substring(0, 80) : texto;
        } catch (RuntimeException ex) {
            return "sem detalhes";
        }
    }

    private static String idDe(JsonNode n) throws IOException {
        String id = n.path("id").asString("");
        if (!ID_DO_DRIVE.matcher(id).matches()) {
            throw new IOException("resposta do Drive sem identificador válido");
        }
        return id;
    }
}
