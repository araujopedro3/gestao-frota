package br.com.gestaofrota.usuarios;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.gestaofrota.PostgresTeste;
import br.com.gestaofrota.RelogioDeTeste;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Fluxos de cadastro, login, sessão, permissões e recuperação de senha pela API real, com PostgreSQL real
 * (docs/TESTES.md, cenários de autenticação). Cada teste usa e-mails e IPs próprios para não interferir nos outros.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresTeste.class, RelogioDeTeste.Config.class})
class AutenticacaoIntegracaoTest {

    private static String emailGestor;

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired RelogioDeTeste relogio;
    ClienteApi api;

    @BeforeEach
    void preparar() throws Exception {
        api = new ClienteApi(mvc);
        if (emailGestor == null) {
            // O primeiro cadastro deste banco vira o gestor usado pelos testes.
            emailGestor = ClienteApi.emailUnico("gestor");
            api.cadastrar("Gestor", emailGestor, ClienteApi.SENHA, ClienteApi.ipUnico())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.situacao").value("GESTOR_ATIVO"))
                .andExpect(jsonPath("$.codigosEmergencia.length()").value(10));
        }
    }

    @AfterEach
    void voltarORelogio() {
        relogio.zerar();
    }

    // ---------------------------------------------------------------- cadastro

    @Test
    void cadastroIgnoraPapelEnviadoPeloClienteENasceAguardando() throws Exception {
        String email = ClienteApi.emailUnico("espertinho");
        mvc.perform(post("/api/auth/cadastro").contentType(MediaType.APPLICATION_JSON)
                .content("{\"nome\":\"X\",\"email\":\"" + email + "\",\"senha\":\"" + ClienteApi.SENHA
                    + "\",\"papel\":\"GESTOR\",\"ativo\":true}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.situacao").value("AGUARDANDO_APROVACAO"))
            .andExpect(jsonPath("$.codigosEmergencia").doesNotExist());
        assertThat(jdbc.sql("SELECT papel || '/' || ativo FROM usuarios WHERE email = :e").param("e", email)
            .query(String.class).single()).isEqualTo("MOTORISTA/false");
    }

    @Test
    void emailDuplicadoComOutraGrafiaDa409() throws Exception {
        String email = ClienteApi.emailUnico("dup");
        api.cadastrar("A", email, ClienteApi.SENHA, ClienteApi.ipUnico()).andExpect(status().isCreated());
        api.cadastrar("B", " " + email.toUpperCase() + " ", ClienteApi.SENHA, ClienteApi.ipUnico())
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.codigo").value("EMAIL_JA_CADASTRADO"));
    }

    @Test
    void senhaCurtaELongaDemaisSaoRecusadas() throws Exception {
        api.cadastrar("A", ClienteApi.emailUnico("curta"), "1234567", ClienteApi.ipUnico())
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.codigo").value("SENHA_FRACA"));
        // 37 "ç" = 37 caracteres, mas 74 bytes em UTF-8: passa do limite do BCrypt.
        api.cadastrar("A", ClienteApi.emailUnico("longa"), "ç".repeat(37), ClienteApi.ipUnico())
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.codigo").value("SENHA_LONGA_DEMAIS"));
    }

    // ---------------------------------------------------------------- login e aprovação

    @Test
    void contaAguardandoSoRevelaSituacaoComSenhaCorreta() throws Exception {
        String email = novoMotoristaAguardando();
        api.login(email, "senha-errada-123", UUID.randomUUID(), ClienteApi.ipUnico())
            .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.codigo").value("CREDENCIAIS_INVALIDAS"));
        api.login(email, ClienteApi.SENHA, UUID.randomUUID(), ClienteApi.ipUnico())
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.codigo").value("AGUARDANDO_APROVACAO"));
        api.login(ClienteApi.emailUnico("ninguem"), ClienteApi.SENHA, UUID.randomUUID(), ClienteApi.ipUnico())
            .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.codigo").value("CREDENCIAIS_INVALIDAS"));
    }

    @Test
    void gestorAprovaEMotoristaEntraMasNaoAcessaRotasDoGestor() throws Exception {
        String email = novoMotoristaAtivo();
        var motorista = api.entrar(email, ClienteApi.SENHA);
        api.getCom(motorista.tokenAcesso(), "/api/eu")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.email").value(email))
            .andExpect(jsonPath("$.papel").value("MOTORISTA"));
        api.getCom(motorista.tokenAcesso(), "/api/gestor/usuarios")
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.codigo").value("PERMISSAO_NEGADA"));
        api.getCom(motorista.tokenAcesso(), "/api/gestor/auditoria").andExpect(status().isForbidden());
    }

    @Test
    void desativarCortaOAcessoNaHora() throws Exception {
        String email = novoMotoristaAtivo();
        var motorista = api.entrar(email, ClienteApi.SENHA);
        var gestor = api.entrar(emailGestor, ClienteApi.SENHA);

        api.postCom(gestor.tokenAcesso(), "/api/gestor/usuarios/" + motorista.usuarioId() + "/desativar", null)
            .andExpect(status().isOk()).andExpect(jsonPath("$.situacao").value("INATIVO"));

        // O token de acesso ainda não expirou, mas a próxima requisição já é recusada.
        api.getCom(motorista.tokenAcesso(), "/api/eu").andExpect(status().isUnauthorized());
        api.renovar(motorista.renovacao()).andExpect(status().isUnauthorized());
        api.login(email, ClienteApi.SENHA, UUID.randomUUID(), ClienteApi.ipUnico())
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.codigo").value("USUARIO_DESATIVADO"));
    }

    @Test
    void gestorNaoDesativaASiMesmo() throws Exception {
        var gestor = api.entrar(emailGestor, ClienteApi.SENHA);
        api.postCom(gestor.tokenAcesso(), "/api/gestor/usuarios/" + gestor.usuarioId() + "/desativar", null)
            .andExpect(status().isUnprocessableContent())
            .andExpect(jsonPath("$.codigo").value("NAO_PODE_DESATIVAR_A_SI_MESMO"));
    }

    @Test
    void promocaoExigeASenhaDoGestor() throws Exception {
        String email = novoMotoristaAtivo();
        var motorista = api.entrar(email, ClienteApi.SENHA);
        var gestor = api.entrar(emailGestor, ClienteApi.SENHA);
        String url = "/api/gestor/usuarios/" + motorista.usuarioId() + "/promover";

        api.postCom(gestor.tokenAcesso(), url, Map.of("senhaConfirmacao", "errada-errada"))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.codigo").value("SENHA_INCORRETA"));
        api.postCom(gestor.tokenAcesso(), url, Map.of("senhaConfirmacao", ClienteApi.SENHA))
            .andExpect(status().isOk()).andExpect(jsonPath("$.papel").value("GESTOR"));
        // O novo papel vale já no próximo token (o papel é lido do banco a cada requisição).
        api.getCom(motorista.tokenAcesso(), "/api/gestor/usuarios").andExpect(status().isOk());
    }

    // ---------------------------------------------------------------- tokens

    @Test
    void semTokenOuComTokenInventadoDa401() throws Exception {
        mvc.perform(get("/api/eu")).andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.codigo").value("NAO_AUTENTICADO"));
        api.getCom("token-inventado", "/api/eu").andExpect(status().isUnauthorized());
    }

    @Test
    void tokenDeAcessoExpiraEm30Minutos() throws Exception {
        var s = api.entrar(novoMotoristaAtivo(), ClienteApi.SENHA);
        relogio.avancar(Duration.ofMinutes(29));
        api.getCom(s.tokenAcesso(), "/api/eu").andExpect(status().isOk());
        relogio.avancar(Duration.ofMinutes(2));
        api.getCom(s.tokenAcesso(), "/api/eu").andExpect(status().isUnauthorized());
        // A renovação continua valendo e devolve um token de acesso novo.
        String novo = api.ler(api.renovar(s.renovacao()).andExpect(status().isOk())).get("tokenAcesso").asString();
        api.getCom(novo, "/api/eu").andExpect(status().isOk());
    }

    /**
     * Abas do mesmo navegador dividem o cookie: se outra pessoa entrar numa aba, a renovação da outra aba devolve o
     * token DESSA pessoa. A resposta diz de quem é o token, para a aba perceber a troca e não gravar os dados de uma
     * pessoa no banco local de outra (correção da 10.5).
     */
    @Test
    void renovacaoDizDeQuemEOToken() throws Exception {
        var motorista = api.entrar(novoMotoristaAtivo(), ClienteApi.SENHA);
        var r = api.ler(api.renovar(motorista.renovacao()).andExpect(status().isOk()));
        assertThat(r.get("usuarioId").asString()).isEqualTo(motorista.usuarioId().toString());
    }

    @Test
    void renovacaoRotacionaOsTokens() throws Exception {
        var s = api.entrar(novoMotoristaAtivo(), ClienteApi.SENHA);
        var resposta = api.renovar(s.renovacao()).andExpect(status().isOk())
            .andExpect(header().string("Set-Cookie", org.hamcrest.Matchers.allOf(
                org.hamcrest.Matchers.containsString("HttpOnly"),
                org.hamcrest.Matchers.containsString("SameSite=Strict"),
                org.hamcrest.Matchers.containsString("Path=/api/auth"))))
            .andReturn().getResponse();
        assertThat(resposta.getCookie("frota_renovacao").getValue()).isNotEqualTo(s.renovacao().getValue());
        // O token de acesso antigo deixa de valer, porque a sessão guarda só o par atual.
        api.getCom(s.tokenAcesso(), "/api/eu").andExpect(status().isUnauthorized());
    }

    @Test
    void reusoDentroDaToleranciaEhAceito() throws Exception {
        // Simula a resposta da renovação perdida na rede: o aplicativo tenta de novo com o mesmo cookie.
        var s = api.entrar(novoMotoristaAtivo(), ClienteApi.SENHA);
        api.renovar(s.renovacao()).andExpect(status().isOk());
        relogio.avancar(Duration.ofSeconds(30));
        api.renovar(s.renovacao()).andExpect(status().isOk());
    }

    @Test
    void reusoForaDaToleranciaRevogaASessaoInteira() throws Exception {
        var s = api.entrar(novoMotoristaAtivo(), ClienteApi.SENHA);
        var novoCookie = api.renovar(s.renovacao()).andExpect(status().isOk()).andReturn().getResponse()
            .getCookie("frota_renovacao");
        relogio.avancar(Duration.ofMinutes(2));

        // Alguém usa o token antigo (copiado): a sessão inteira cai, inclusive para o dono legítimo.
        api.renovar(s.renovacao()).andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.codigo").value("SESSAO_INVALIDA"));
        api.renovar(novoCookie).andExpect(status().isUnauthorized());
        assertThat(jdbc.sql("SELECT motivo_revogacao FROM sessoes WHERE usuario_id = :u")
            .param("u", s.usuarioId()).query(String.class).single()).isEqualTo("REUSO_DETECTADO");
        assertThat(jdbc.sql("SELECT count(*) FROM auditoria WHERE usuario_id = :u AND operacao = 'REUSO_DE_TOKEN_DETECTADO'")
            .param("u", s.usuarioId()).query(Long.class).single()).isEqualTo(1);
    }

    @Test
    void renovacaoExpiraEm30Dias() throws Exception {
        var s = api.entrar(novoMotoristaAtivo(), ClienteApi.SENHA);
        relogio.avancar(Duration.ofDays(30).plusMinutes(1));
        api.renovar(s.renovacao()).andExpect(status().isUnauthorized());
    }

    @Test
    void rotasDeCookieExigemCabecalhoEMesmaOrigem() throws Exception {
        var s = api.entrar(novoMotoristaAtivo(), ClienteApi.SENHA);
        mvc.perform(post("/api/auth/renovar").cookie(s.renovacao()))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.codigo").value("ORIGEM_INVALIDA"));
        mvc.perform(post("/api/auth/renovar").cookie(s.renovacao()).header("X-Frota-Csrf", "1")
                .header("Origin", "https://site-malicioso.example"))
            .andExpect(status().isForbidden());
        mvc.perform(post("/api/auth/renovar").cookie(s.renovacao()).header("X-Frota-Csrf", "1")
                .header("Origin", "http://localhost"))
            .andExpect(status().isOk());
    }

    @Test
    void sairEncerraASessao() throws Exception {
        var s = api.entrar(novoMotoristaAtivo(), ClienteApi.SENHA);
        mvc.perform(post("/api/auth/sair").cookie(s.renovacao()).header("X-Frota-Csrf", "1"))
            .andExpect(status().isNoContent());
        api.getCom(s.tokenAcesso(), "/api/eu").andExpect(status().isUnauthorized());
        api.renovar(s.renovacao()).andExpect(status().isUnauthorized());
    }

    @Test
    void novoLoginNoMesmoAparelhoEncerraASessaoAnterior() throws Exception {
        String email = novoMotoristaAtivo();
        UUID aparelho = UUID.randomUUID();
        var primeira = api.entrar(email, ClienteApi.SENHA, aparelho);
        var segunda = api.entrar(email, ClienteApi.SENHA, aparelho);
        api.getCom(primeira.tokenAcesso(), "/api/eu").andExpect(status().isUnauthorized());
        api.getCom(segunda.tokenAcesso(), "/api/eu").andExpect(status().isOk());
        // Em outro aparelho, as duas sessões convivem.
        var outroAparelho = api.entrar(email, ClienteApi.SENHA);
        api.getCom(segunda.tokenAcesso(), "/api/eu").andExpect(status().isOk());
        api.getCom(outroAparelho.tokenAcesso(), "/api/eu").andExpect(status().isOk());
    }

    @Test
    void revogarAparelhoDerrubaAsSessoesDele() throws Exception {
        String email = novoMotoristaAtivo();
        var motorista = api.entrar(email, ClienteApi.SENHA);
        var gestor = api.entrar(emailGestor, ClienteApi.SENHA);
        String dispositivoId = api.ler(api.getCom(gestor.tokenAcesso(),
            "/api/gestor/usuarios/" + motorista.usuarioId() + "/dispositivos")).get(0).get("id").asString();

        api.postCom(gestor.tokenAcesso(), "/api/gestor/dispositivos/" + dispositivoId + "/revogar", null)
            .andExpect(status().isNoContent());
        api.getCom(motorista.tokenAcesso(), "/api/eu").andExpect(status().isUnauthorized());
        api.renovar(motorista.renovacao()).andExpect(status().isUnauthorized());
    }

    // ---------------------------------------------------------------- senha

    @Test
    void trocaDeSenhaEncerraAsOutrasSessoesEMantemAAtual() throws Exception {
        String email = novoMotoristaAtivo();
        var celular = api.entrar(email, ClienteApi.SENHA);
        var computador = api.entrar(email, ClienteApi.SENHA);
        api.postCom(computador.tokenAcesso(), "/api/eu/senha",
                Map.of("senhaAtual", ClienteApi.SENHA, "novaSenha", "nova-senha-456"))
            .andExpect(status().isNoContent());
        api.getCom(computador.tokenAcesso(), "/api/eu").andExpect(status().isOk());
        api.getCom(celular.tokenAcesso(), "/api/eu").andExpect(status().isUnauthorized());
        api.entrar(email, "nova-senha-456");
    }

    @Test
    void redefinicaoComCodigoDoGestor() throws Exception {
        String email = novoMotoristaAtivo();
        var antiga = api.entrar(email, ClienteApi.SENHA);
        var gestor = api.entrar(emailGestor, ClienteApi.SENHA);
        String codigo = api.ler(api.postCom(gestor.tokenAcesso(),
                "/api/gestor/usuarios/" + antiga.usuarioId() + "/codigo-redefinicao", null)
            .andExpect(status().isOk())).get("codigo").asString();
        assertThat(codigo).matches("[0-9A-Z]{4}-[0-9A-Z]{4}-[0-9A-Z]{4}");

        // Digitado em minúsculas e sem hífens: a normalização aceita.
        redefinir(email, codigo.replace("-", "").toLowerCase(), "redefinida-789", ClienteApi.ipUnico())
            .andExpect(status().isNoContent());
        api.getCom(antiga.tokenAcesso(), "/api/eu").andExpect(status().isUnauthorized());
        api.entrar(email, "redefinida-789");
        // Uso único.
        redefinir(email, codigo, "outra-senha-000", ClienteApi.ipUnico())
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.codigo").value("CODIGO_INVALIDO"));
    }

    @Test
    void codigoDeRedefinicaoExpiraEm24Horas() throws Exception {
        String email = novoMotoristaAtivo();
        var motorista = api.entrar(email, ClienteApi.SENHA);
        var gestor = api.entrar(emailGestor, ClienteApi.SENHA);
        String codigo = api.ler(api.postCom(gestor.tokenAcesso(),
            "/api/gestor/usuarios/" + motorista.usuarioId() + "/codigo-redefinicao", null)).get("codigo").asString();
        relogio.avancar(Duration.ofHours(24).plusMinutes(1));
        redefinir(email, codigo, "redefinida-789", ClienteApi.ipUnico()).andExpect(status().isBadRequest());
    }

    @Test
    void gestorRecuperaAPropriaSenhaComCodigoDeEmergencia() throws Exception {
        String email = ClienteApi.emailUnico("gestor2");
        String motorista = novoMotoristaAtivo(email);
        var gestor = api.entrar(emailGestor, ClienteApi.SENHA);
        var outro = api.entrar(motorista, ClienteApi.SENHA);
        api.postCom(gestor.tokenAcesso(), "/api/gestor/usuarios/" + outro.usuarioId() + "/promover",
            Map.of("senhaConfirmacao", ClienteApi.SENHA)).andExpect(status().isOk());

        var codigos = api.ler(api.postCom(outro.tokenAcesso(), "/api/gestor/eu/codigos-emergencia",
            Map.of("senhaConfirmacao", ClienteApi.SENHA)).andExpect(status().isOk())).get("codigos");
        assertThat(codigos.size()).isEqualTo(10);
        assertThat(codigos.get(0).asString()).matches("[0-9A-Z]{4}(-[0-9A-Z]{4}){3}");

        redefinir(email, codigos.get(3).asString(), "emergencia-321", ClienteApi.ipUnico())
            .andExpect(status().isNoContent());
        api.entrar(email, "emergencia-321");
    }

    // ---------------------------------------------------------------- limite de tentativas

    @Test
    void cincoSenhasErradasBloqueiamMesmoComASenhaCerta() throws Exception {
        String email = novoMotoristaAtivo();
        String ip = ClienteApi.ipUnico();
        for (int i = 0; i < 5; i++) {
            api.login(email, "senha-errada-" + i, UUID.randomUUID(), ip).andExpect(status().isUnauthorized());
        }
        api.login(email, ClienteApi.SENHA, UUID.randomUUID(), ip)
            .andExpect(status().isTooManyRequests())
            .andExpect(header().string("Retry-After", "900"))
            .andExpect(jsonPath("$.codigo").value("MUITAS_TENTATIVAS"));
        // De outro IP o dono da conta ainda entra (o bloqueio é por e-mail + IP).
        api.login(email, ClienteApi.SENHA, UUID.randomUUID(), ClienteApi.ipUnico()).andExpect(status().isOk());
        // Passada a janela de 15 minutos, o mesmo IP volta a poder tentar.
        relogio.avancar(Duration.ofMinutes(16));
        api.login(email, ClienteApi.SENHA, UUID.randomUUID(), ip).andExpect(status().isOk());
    }

    // ---------------------------------------------------------------- cabeçalhos

    @Test
    void cabecalhosDeSegurancaPresentes() throws Exception {
        mvc.perform(get("/api/saude"))
            .andExpect(header().string("Cache-Control", "no-store"))
            .andExpect(header().string("X-Content-Type-Options", "nosniff"))
            .andExpect(header().string("Referrer-Policy", "no-referrer"))
            .andExpect(header().string("Content-Security-Policy",
                org.hamcrest.Matchers.containsString("frame-ancestors 'none'")));
    }

    // ---------------------------------------------------------------- apoio

    private String novoMotoristaAguardando() throws Exception {
        String email = ClienteApi.emailUnico("motorista");
        api.cadastrar("Motorista", email, ClienteApi.SENHA, ClienteApi.ipUnico()).andExpect(status().isCreated());
        return email;
    }

    private String novoMotoristaAtivo() throws Exception {
        return novoMotoristaAtivo(ClienteApi.emailUnico("motorista"));
    }

    private String novoMotoristaAtivo(String email) throws Exception {
        api.cadastrar("Motorista", email, ClienteApi.SENHA, ClienteApi.ipUnico()).andExpect(status().isCreated());
        UUID id = jdbc.sql("SELECT id FROM usuarios WHERE email = :e").param("e", email).query(UUID.class).single();
        var gestor = api.entrar(emailGestor, ClienteApi.SENHA);
        api.postCom(gestor.tokenAcesso(), "/api/gestor/usuarios/" + id + "/aprovar", null)
            .andExpect(status().isOk()).andExpect(jsonPath("$.situacao").value("ATIVO"));
        return email;
    }

    private org.springframework.test.web.servlet.ResultActions redefinir(String email, String codigo, String nova,
                                                                        String ip) throws Exception {
        return mvc.perform(post("/api/auth/redefinir").contentType(MediaType.APPLICATION_JSON)
            .content("{\"email\":\"" + email + "\",\"codigo\":\"" + codigo + "\",\"novaSenha\":\"" + nova + "\"}")
            .with(r -> { r.setRemoteAddr(ip); return r; }));
    }
}
