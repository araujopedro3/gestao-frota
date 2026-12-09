package br.com.gestaofrota.notificacoes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.gestaofrota.PostgresTeste;
import br.com.gestaofrota.RelogioDeTeste;
import br.com.gestaofrota.notificacoes.aplicacao.CanalPush;
import br.com.gestaofrota.notificacoes.aplicacao.EnvioDeNotificacoes;
import br.com.gestaofrota.notificacoes.aplicacao.WebPush;
import br.com.gestaofrota.operacao.Cenario;
import br.com.gestaofrota.usuarios.ClienteApi;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Etapa 10.7: notificações do começo ao fim, com PostgreSQL real. O "serviço de push" é falso (guarda o que
 * receberia), e o teste DECIFRA cada mensagem com a chave privada do aparelho, como o navegador faria: assim confere
 * o texto, que nenhum valor financeiro vai junto e que a cifra funciona de ponta a ponta.
 *
 * <p>Banco próprio (teste.banco=notificacoes): o primeiro cadastro vira o gestor.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresTeste.class, RelogioDeTeste.Config.class, NotificacoesIntegracaoTest.CanalFalso.class})
@TestPropertySource(properties = {"teste.banco=notificacoes", "app.push.relogio-ms=3600000"})
class NotificacoesIntegracaoTest {

    static final KeyPair VAPID;

    static {
        try {
            VAPID = WebPush.novoParDeChaves();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void chaves(DynamicPropertyRegistry r) {
        var b64 = Base64.getUrlEncoder().withoutPadding();
        r.add("app.push.vapid-publica", () -> b64.encodeToString(WebPush.publicaEmBytes(VAPID)));
        r.add("app.push.vapid-privada", () -> b64.encodeToString(WebPush.privadaEmBytes(VAPID)));
        r.add("app.push.contato", () -> "https://frota.exemplo");
    }

    /** Guarda cada envio e responde o status configurado para o endereço (201 se nada for dito). */
    @TestConfiguration
    static class CanalFalso {
        static final List<Envio> ENVIOS = new CopyOnWriteArrayList<>();
        static final Map<String, Integer> RESPOSTAS = new ConcurrentHashMap<>();

        record Envio(String endpoint, Map<String, String> cabecalhos, byte[] corpo) {
        }

        @Bean
        @Primary
        CanalPush canalFalso() {
            return (endpoint, cabecalhos, corpo) -> {
                ENVIOS.add(new Envio(endpoint, Map.copyOf(cabecalhos), corpo));
                return RESPOSTAS.getOrDefault(endpoint, 201);
            };
        }
    }

    /** Um aparelho de mentira: chaves de verdade, para decifrar o que chega. */
    record Aparelho(String endpoint, KeyPair par, byte[] auth) {
        static Aparelho novo(String servico) throws Exception {
            byte[] auth = new byte[16];
            new SecureRandom().nextBytes(auth);
            return new Aparelho(servico + UUID.randomUUID(), WebPush.novoParDeChaves(), auth);
        }

        Map<String, Object> inscricao() {
            var b64 = Base64.getUrlEncoder().withoutPadding();
            return Map.of("endpoint", endpoint, "expirationTime", "", "keys",
                Map.of("p256dh", b64.encodeToString(WebPush.publicaEmBytes(par)), "auth", b64.encodeToString(auth)));
        }
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired EnvioDeNotificacoes envio;
    @Autowired RelogioDeTeste relogio;
    ClienteApi api;
    static String gestor;
    static UUID gestorId;

    @BeforeEach
    void preparar() throws Exception {
        api = new ClienteApi(mvc);
        CanalFalso.ENVIOS.clear();
        CanalFalso.RESPOSTAS.clear();
        relogio.zerar();
        synchronized (NotificacoesIntegracaoTest.class) {
            if (gestor == null) {
                String email = ClienteApi.emailUnico("gestor-notif");
                api.cadastrar("Gestora Ana", email, ClienteApi.SENHA, ClienteApi.ipUnico()).andExpect(status().isCreated());
                var s = api.entrar(email, ClienteApi.SENHA);
                gestor = s.tokenAcesso();
                gestorId = s.usuarioId();
            }
        }
    }

    @Test
    void doComecoAoFim() throws Exception {
        var ze = motorista("Zé Motorista");
        Aparelho celularDoZe = Aparelho.novo("https://fcm.googleapis.com/fcm/send/");
        Aparelho celularDaGestora = Aparelho.novo("https://web.push.apple.com/");
        inscrever(ze.tokenAcesso(), celularDoZe);
        inscrever(gestor, celularDaGestora);
        assertThat(api.ler(api.getCom(gestor, "/api/notificacoes/inscricao?endpoint=" + celularDaGestora.endpoint())
            .andExpect(status().isOk())).get("ativo").asBoolean()).isTrue();

        // 1. O gestor cria a viagem: o Zé é avisado; a gestora (quem criou) não.
        String cam = caminhao();
        String placa = jdbc.sql("SELECT placa FROM caminhoes WHERE id = :id").param("id", UUID.fromString(cam))
            .query(String.class).single();
        String viagem = api.ler(api.postCom(gestor, "/api/gestor/viagens", Cenario.dadosViagem(ze.usuarioId(), cam,
            "12345.67")).andExpect(status().isCreated())).get("viagem").get("id").asString();
        assertThat(envio.enviarPendentes()).isEqualTo(1);
        assertThat(CanalFalso.ENVIOS).hasSize(1);
        var paraOZe = CanalFalso.ENVIOS.getFirst();
        assertThat(paraOZe.endpoint()).isEqualTo(celularDoZe.endpoint());
        assertThat(paraOZe.cabecalhos()).containsEntry("Content-Encoding", "aes128gcm").containsEntry("TTL", "86400")
            .containsKey("Authorization");
        assertThat(paraOZe.cabecalhos().get("Authorization")).startsWith("vapid t=");
        JsonNode m = decifrar(celularDoZe, paraOZe.corpo());
        assertThat(m.get("titulo").asString()).isEqualTo("Nova viagem para você");
        assertThat(m.get("corpo").asString()).isEqualTo("Rio Verde/GO → Santos/SP · caminhão " + placa);
        assertThat(m.get("url").asString()).isEqualTo("/minhas-viagens/" + viagem);
        assertThat(m.toString()).doesNotContain("12345", "12.345");             // o frete nunca vai junto

        // 2. O Zé inicia: a gestora é avisada, com motorista, caminhão, rota, data e hora; o Zé (quem fez) não.
        CanalFalso.ENVIOS.clear();
        api.postCom(ze.tokenAcesso(), "/api/motorista/viagens/" + viagem + "/iniciar",
            Map.of("kmInicial", 100_000, "dataSaida", Cenario.hoje().toString())).andExpect(status().isOk());
        assertThat(envio.enviarPendentes()).isEqualTo(1);
        assertThat(CanalFalso.ENVIOS).extracting(CanalFalso.Envio::endpoint).containsExactly(celularDaGestora.endpoint());
        JsonNode inicio = decifrar(celularDaGestora, CanalFalso.ENVIOS.getFirst().corpo());
        assertThat(inicio.get("titulo").asString()).isEqualTo("Viagem iniciada");
        assertThat(inicio.get("corpo").asString())
            .matches("Zé Motorista · " + placa + " · Rio Verde/GO → Santos/SP · \\d{2}/\\d{2}/\\d{4} às \\d{2}:\\d{2}");
        assertThat(inicio.get("url").asString()).isEqualTo("/viagens/" + viagem);

        // 3. Reenvio do mesmo início (o aparelho não soube da resposta): nada de notificação repetida.
        CanalFalso.ENVIOS.clear();
        api.postCom(ze.tokenAcesso(), "/api/motorista/viagens/" + viagem + "/iniciar",
            Map.of("kmInicial", 100_000, "dataSaida", Cenario.hoje().toString())).andExpect(status().isOk());
        assertThat(envio.enviarPendentes()).isZero();
        assertThat(CanalFalso.ENVIOS).isEmpty();

        // 4. O serviço de push está fora do ar (503): fica na fila, com nova tentativa em 1 minuto.
        CanalFalso.RESPOSTAS.put(celularDaGestora.endpoint(), 503);
        api.postCom(ze.tokenAcesso(), "/api/motorista/viagens/" + viagem + "/finalizar",
            Map.of("kmFinal", 100_800, "dataChegada", Cenario.hoje().toString())).andExpect(status().isOk());
        assertThat(envio.enviarPendentes()).isZero();
        var fila = jdbc.sql("SELECT tentativas, ultimo_erro FROM notificacoes WHERE viagem_id = :v AND tipo = 'VIAGEM_FINALIZADA'")
            .param("v", UUID.fromString(viagem)).query((rs, i) -> rs.getInt(1) + " " + rs.getString(2)).single();
        assertThat(fila).isEqualTo("1 Serviço de push respondeu 503");
        assertThat(envio.enviarPendentes()).isZero();                      // antes de 1 minuto, nem tenta
        CanalFalso.RESPOSTAS.clear();
        CanalFalso.ENVIOS.clear();
        relogio.avancar(Duration.ofSeconds(61));
        assertThat(envio.enviarPendentes()).isEqualTo(1);
        // Reenvio com a MESMA etiqueta: se a primeira tivesse chegado, o aparelho substitui em vez de duplicar.
        JsonNode fim = decifrar(celularDaGestora, CanalFalso.ENVIOS.getFirst().corpo());
        assertThat(fim.get("titulo").asString()).isEqualTo("Viagem finalizada");
        assertThat(fim.get("tag").asString()).isNotBlank();

        // 5. Aparelho que não existe mais (410): a inscrição é desativada.
        relogio.zerar();
        CanalFalso.RESPOSTAS.put(celularDoZe.endpoint(), 410);
        String outra = api.ler(api.postCom(gestor, "/api/gestor/viagens", Cenario.dadosViagem(ze.usuarioId(), cam,
            "100.00")).andExpect(status().isCreated())).get("viagem").get("id").asString();
        envio.enviarPendentes();
        assertThat(api.ler(api.getCom(ze.tokenAcesso(), "/api/notificacoes/inscricao?endpoint=" + celularDoZe.endpoint())
            .andExpect(status().isOk())).get("ativo").asBoolean()).isFalse();
        assertThat(jdbc.sql("SELECT desistida_em IS NOT NULL FROM notificacoes WHERE viagem_id = :v")
            .param("v", UUID.fromString(outra)).query(Boolean.class).single()).isTrue();
    }

    @Test
    void cadaUmMexeSoNaPropriaInscricaoEEnderecoDesconhecidoERecusado() throws Exception {
        var m = motorista("Motorista Curioso");
        Aparelho celular = Aparelho.novo("https://fcm.googleapis.com/fcm/send/");
        inscrever(gestor, celular);

        // O motorista não desativa o aparelho do gestor (mesmo sabendo o endereço).
        api.postCom(m.tokenAcesso(), "/api/notificacoes/inscricao/cancelar", Map.of("endpoint", celular.endpoint()))
            .andExpect(status().isNoContent());
        assertThat(ativa(celular)).isTrue();
        api.postCom(gestor, "/api/notificacoes/inscricao/cancelar", Map.of("endpoint", celular.endpoint()))
            .andExpect(status().isNoContent());
        assertThat(ativa(celular)).isFalse();

        // Mesmo aparelho, outra pessoa entra e ativa: a inscrição passa a ser dela.
        inscrever(m.tokenAcesso(), celular);
        assertThat(jdbc.sql("SELECT usuario_id FROM inscricoes_push WHERE endpoint = :e").param("e", celular.endpoint())
            .query(UUID.class).single()).isEqualTo(m.usuarioId());

        // Endereço fora dos serviços de push conhecidos: recusado (o servidor não faz requisição para qualquer lugar).
        Map<String, Object> interna = new LinkedHashMap<>(celular.inscricao());
        interna.put("endpoint", "https://169.254.169.254/latest/meta-data");
        api.postCom(m.tokenAcesso(), "/api/notificacoes/inscricao", interna)
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.codigo").value("INSCRICAO_INVALIDA"));
        Map<String, Object> chaveRuim = new LinkedHashMap<>(celular.inscricao());
        chaveRuim.put("keys", Map.of("p256dh", "AAAA", "auth", "AAAA"));
        api.postCom(m.tokenAcesso(), "/api/notificacoes/inscricao", chaveRuim)
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.codigo").value("INSCRICAO_INVALIDA"));

        // Sem login, nada.
        api.getCom(null, "/api/notificacoes/chave").andExpect(status().isUnauthorized());
        assertThat(api.ler(api.getCom(m.tokenAcesso(), "/api/notificacoes/chave").andExpect(status().isOk()))
            .get("chavePublica").asString()).hasSize(87);
    }

    // ---------------------------------------------------------------- apoio

    boolean ativa(Aparelho a) {
        return jdbc.sql("SELECT desativada_em IS NULL FROM inscricoes_push WHERE endpoint = :e")
            .param("e", a.endpoint()).query(Boolean.class).single();
    }

    void inscrever(String token, Aparelho a) throws Exception {
        api.postCom(token, "/api/notificacoes/inscricao", a.inscricao()).andExpect(status().isNoContent());
    }

    ClienteApi.Sessao motorista(String nome) throws Exception {
        String email = ClienteApi.emailUnico("motorista-notif");
        api.cadastrar(nome, email, ClienteApi.SENHA, ClienteApi.ipUnico()).andExpect(status().isCreated());
        UUID id = jdbc.sql("SELECT id FROM usuarios WHERE email = :e").param("e", email).query(UUID.class).single();
        api.postCom(gestor, "/api/gestor/usuarios/" + id + "/aprovar", null).andExpect(status().isOk());
        return api.entrar(email, ClienteApi.SENHA);
    }

    String caminhao() throws Exception {
        Map<String, Object> corpo = new LinkedHashMap<>();
        corpo.put("placa", Cenario.placaAleatoria());
        corpo.put("modelo", "Scania R450");
        corpo.put("ano", 2020);
        corpo.put("capacidadeKg", "25000.00");
        corpo.put("kmAtual", 100_000);
        return api.ler(api.postCom(gestor, "/api/gestor/caminhoes", corpo).andExpect(status().isCreated()))
            .get("id").asString();
    }

    /** O que o navegador faz ao receber (RFC 8291): ECDH com a chave privada do aparelho, HKDF e AES-128-GCM. */
    static JsonNode decifrar(Aparelho a, byte[] corpo) throws Exception {
        ByteBuffer b = ByteBuffer.wrap(corpo);
        byte[] sal = new byte[16];
        b.get(sal);
        b.getInt();
        byte[] publicaDoServidor = new byte[b.get()];
        b.get(publicaDoServidor);
        byte[] cifrado = new byte[b.remaining()];
        b.get(cifrado);

        KeyAgreement ka = KeyAgreement.getInstance("ECDH");
        ka.init(a.par().getPrivate());
        ka.doPhase(WebPush.publicaDeBytes(publicaDoServidor), true);
        byte[] segredo = ka.generateSecret();
        byte[] info = concat("WebPush: info\0".getBytes(StandardCharsets.US_ASCII), WebPush.publicaEmBytes(a.par()),
            publicaDoServidor);
        byte[] ikm = Arrays.copyOf(hmac(hmac(a.auth(), segredo), concat(info, new byte[] {1})), 32);
        byte[] prk = hmac(sal, ikm);
        byte[] cek = Arrays.copyOf(hmac(prk, concat("Content-Encoding: aes128gcm\0".getBytes(StandardCharsets.US_ASCII),
            new byte[] {1})), 16);
        byte[] nonce = Arrays.copyOf(hmac(prk, concat("Content-Encoding: nonce\0".getBytes(StandardCharsets.US_ASCII),
            new byte[] {1})), 12);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(cek, "AES"), new GCMParameterSpec(128, nonce));
        byte[] claro = c.doFinal(cifrado);
        assertThat(claro[claro.length - 1]).isEqualTo((byte) 2);
        return new ObjectMapper().readTree(new String(claro, 0, claro.length - 1, StandardCharsets.UTF_8));
    }

    static byte[] hmac(byte[] chave, byte[] dados) throws Exception {
        Mac m = Mac.getInstance("HmacSHA256");
        m.init(new SecretKeySpec(chave, "HmacSHA256"));
        return m.doFinal(dados);
    }

    static byte[] concat(byte[]... partes) {
        List<Byte> r = new ArrayList<>();
        for (byte[] p : partes) {
            for (byte x : p) {
                r.add(x);
            }
        }
        byte[] s = new byte[r.size()];
        for (int i = 0; i < s.length; i++) {
            s[i] = r.get(i);
        }
        return s;
    }
}
