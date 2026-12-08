package br.com.gestaofrota.usuarios;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import jakarta.servlet.http.Cookie;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Atalhos para os testes falarem com a API de verdade (MockMvc passa por toda a cadeia de segurança). */
public class ClienteApi {

    public static final String SENHA = "senha-de-teste-123";

    /** Resultado de um login: o token de acesso e o cookie de renovação, como o aplicativo teria. */
    public record Sessao(String tokenAcesso, Cookie renovacao, UUID usuarioId, UUID identificadorAparelho) {
    }

    private final MockMvc mvc;
    private final JsonMapper json = JsonMapper.builder().build();

    public ClienteApi(MockMvc mvc) {
        this.mvc = mvc;
    }

    public static String emailUnico(String prefixo) {
        return prefixo + "-" + UUID.randomUUID().toString().substring(0, 8) + "@teste.com";
    }

    public static String ipUnico() {
        var r = new java.util.Random();
        return "10." + r.nextInt(256) + "." + r.nextInt(256) + "." + (1 + r.nextInt(254));
    }

    public ResultActions cadastrar(String nome, String email, String senha, String ip) throws Exception {
        String corpo = json.writeValueAsString(java.util.Map.of("nome", nome, "email", email, "senha", senha));
        return mvc.perform(post("/api/auth/cadastro").contentType(MediaType.APPLICATION_JSON).content(corpo)
            .with(r -> { r.setRemoteAddr(ip); return r; }));
    }

    public ResultActions login(String email, String senha, UUID aparelho, String ip) throws Exception {
        String corpo = json.writeValueAsString(java.util.Map.of("email", email, "senha", senha,
            "dispositivo", java.util.Map.of("identificador", aparelho.toString(), "nome", "Celular de teste",
                "plataforma", "ANDROID")));
        return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(corpo)
            .with(r -> { r.setRemoteAddr(ip); return r; }));
    }

    public Sessao entrar(String email, String senha) throws Exception {
        return entrar(email, senha, UUID.randomUUID());
    }

    public Sessao entrar(String email, String senha, UUID aparelho) throws Exception {
        var resposta = login(email, senha, aparelho, ipUnico()).andReturn().getResponse();
        if (resposta.getStatus() != 200) {
            throw new AssertionError("Login falhou: " + resposta.getStatus() + " " + resposta.getContentAsString());
        }
        JsonNode corpo = json.readTree(resposta.getContentAsString());
        return new Sessao(corpo.get("tokenAcesso").asString(), resposta.getCookie("frota_renovacao"),
            UUID.fromString(corpo.get("usuario").get("id").asString()), aparelho);
    }

    public ResultActions renovar(Cookie cookie) throws Exception {
        MockHttpServletRequestBuilder r = post("/api/auth/renovar").header("X-Frota-Csrf", "1");
        if (cookie != null) {
            r.cookie(cookie);
        }
        return mvc.perform(r);
    }

    public ResultActions getCom(String token, String url) throws Exception {
        return mvc.perform(get(url).header("Authorization", "Bearer " + token));
    }

    public ResultActions postCom(String token, String url, Object corpo) throws Exception {
        var r = post(url).header("Authorization", "Bearer " + token);
        if (corpo != null) {
            r.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(corpo));
        }
        return mvc.perform(r);
    }

    public ResultActions patchCom(String token, String url, Object corpo) throws Exception {
        return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch(url)
            .header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(corpo)));
    }

    public JsonNode ler(ResultActions resultado) throws Exception {
        return lerTexto(resultado.andReturn().getResponse().getContentAsString());
    }

    public JsonNode lerTexto(String corpo) {
        return json.readTree(corpo);
    }
}
