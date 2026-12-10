package br.com.gestaofrota.anexos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.gestaofrota.PostgresTeste;
import br.com.gestaofrota.RelogioDeTeste;
import br.com.gestaofrota.anexos.aplicacao.ArmazenamentoDeArquivos;
import br.com.gestaofrota.operacao.Cenario;
import br.com.gestaofrota.usuarios.ClienteApi;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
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
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;

/**
 * Etapa 10.8 (D-057): anexos com PostgreSQL real. O Drive é trocado por um armazenamento em memória (o cliente do
 * Drive tem teste próprio, {@code GoogleDriveTest}). Confere quem vê, quem anexa, o tipo pelo conteúdo, reenvio,
 * limite, remoção sem apagar e o Drive fora do ar.
 *
 * <p>Banco próprio (teste.banco=anexos): o primeiro cadastro vira o gestor.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresTeste.class, RelogioDeTeste.Config.class, AnexosIntegracaoTest.DriveFalso.class})
@TestPropertySource(properties = "teste.banco=anexos")
class AnexosIntegracaoTest {

    static final byte[] JPEG = bytes(new int[] {0xFF, 0xD8, 0xFF, 0xE0}, "foto do cupom");
    static final byte[] PDF = "%PDF-1.4\nnota fiscal\n%%EOF".getBytes(StandardCharsets.US_ASCII);

    @TestConfiguration
    static class DriveFalso {
        static final Map<String, byte[]> ARQUIVOS = new ConcurrentHashMap<>();
        static final Map<String, Map<String, String>> PROPRIEDADES = new ConcurrentHashMap<>();
        static final AtomicInteger ENVIOS = new AtomicInteger();
        static final AtomicBoolean FORA_DO_AR = new AtomicBoolean();
        static final AtomicBoolean ATIVO = new AtomicBoolean(true);

        @Bean
        @Primary
        ArmazenamentoDeArquivos driveFalso() {
            return new ArmazenamentoDeArquivos() {
                @Override
                public boolean ativo() {
                    return ATIVO.get();
                }

                @Override
                public String guardar(String nome, String tipo, byte[] conteudo, Map<String, String> propriedades)
                    throws IOException {
                    if (FORA_DO_AR.get()) {
                        throw new IOException("Drive fora do ar");
                    }
                    ENVIOS.incrementAndGet();
                    String id = "drive" + UUID.randomUUID().toString().replace("-", "");
                    ARQUIVOS.put(id, conteudo.clone());
                    PROPRIEDADES.put(id, Map.copyOf(propriedades));
                    return id;
                }

                @Override
                public byte[] ler(String arquivoId) throws IOException {
                    if (FORA_DO_AR.get()) {
                        throw new IOException("Drive fora do ar");
                    }
                    return ARQUIVOS.get(arquivoId).clone();
                }
            };
        }
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    ClienteApi api;
    static String gestor;

    @BeforeEach
    void preparar() throws Exception {
        api = new ClienteApi(mvc);
        DriveFalso.FORA_DO_AR.set(false);
        DriveFalso.ATIVO.set(true);
        synchronized (AnexosIntegracaoTest.class) {
            if (gestor == null) {
                String email = ClienteApi.emailUnico("gestor-anexos");
                api.cadastrar("Gestora Anexos", email, ClienteApi.SENHA, ClienteApi.ipUnico())
                    .andExpect(status().isCreated());
                gestor = api.entrar(email, ClienteApi.SENHA).tokenAcesso();
            }
        }
    }

    @Test
    void motoristaEGestorAnexamEVeemSoOQuePodem() throws Exception {
        var ze = motorista("Zé Anexo");
        String viagem = viagemIniciada(ze);
        String daDoZe = despesa(ze.tokenAcesso(), "/api/motorista/viagens/", viagem, "PEDAGIO", "40.00");
        String doGestor = despesa(gestor, "/api/gestor/viagens/", viagem, "MANUTENCAO", "500.00");
        String receb = recebimento(viagem);

        // O Zé anexa a foto na despesa que ele lançou.
        UUID foto = UUID.randomUUID();
        int enviosAntes = DriveFalso.ENVIOS.get();
        JsonNode r = api.ler(enviar(ze.tokenAcesso(), foto, "DESPESA", daDoZe, "C:\\fotos\\cupom pedágio.jpg", JPEG)
            .andExpect(status().isCreated()));
        assertThat(r.get("tipo").asString()).isEqualTo("image/jpeg");
        assertThat(r.get("nomeOriginal").asString()).isEqualTo("cupom pedágio.jpg");
        assertThat(r.get("enviadoPorVoce").asBoolean()).isTrue();
        String driveId = jdbc.sql("SELECT drive_arquivo_id FROM anexos WHERE id = :id").param("id", foto)
            .query(String.class).single();
        assertThat(DriveFalso.PROPRIEDADES.get(driveId)).containsEntry("viagemId", viagem)
            .containsEntry("alvo", "DESPESA").containsEntry("anexoId", foto.toString());

        // Reenvio do mesmo anexo (a resposta se perdeu): devolve o mesmo, sem mandar de novo ao Drive.
        enviar(ze.tokenAcesso(), foto, "DESPESA", daDoZe, "cupom.jpg", JPEG).andExpect(status().isCreated())
            .andExpect(jsonPath("$.id").value(foto.toString()));
        assertThat(DriveFalso.ENVIOS.get()).isEqualTo(enviosAntes + 1);
        // O mesmo ID com outro conteúdo é outro anexo: recusado.
        enviar(ze.tokenAcesso(), foto, "DESPESA", daDoZe, "cupom.jpg", PDF).andExpect(status().isConflict())
            .andExpect(jsonPath("$.codigo").value("ID_JA_USADO"));

        // Tipo pelo conteúdo: texto com nome de foto não passa.
        enviar(ze.tokenAcesso(), UUID.randomUUID(), "DESPESA", daDoZe, "falso.jpg",
            "<script>alert(1)</script>".getBytes(StandardCharsets.UTF_8))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.codigo").value("TIPO_NAO_ACEITO"));

        // Na despesa do gestor o Zé não anexa (mas vê os anexos dela: D-051).
        enviar(ze.tokenAcesso(), UUID.randomUUID(), "DESPESA", doGestor, "x.jpg", JPEG)
            .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.codigo").value("ANEXO_NAO_PERMITIDO"));
        UUID notaDoGestor = UUID.randomUUID();
        enviar(gestor, notaDoGestor, "DESPESA", doGestor, "nota.pdf", PDF).andExpect(status().isCreated());

        // Recebimento: só o gestor. O motorista não anexa, não vê na lista e não abre pelo ID.
        UUID comprovantePix = UUID.randomUUID();
        enviar(gestor, comprovantePix, "RECEBIMENTO", receb, "pix.pdf", PDF).andExpect(status().isCreated());
        enviar(ze.tokenAcesso(), UUID.randomUUID(), "RECEBIMENTO", receb, "pix.pdf", PDF)
            .andExpect(status().isNotFound());
        JsonNode doZe = lista(ze.tokenAcesso(), viagem);
        assertThat(doZe.get("ativo").asBoolean()).isTrue();
        assertThat(ids(doZe)).containsExactlyInAnyOrder(foto.toString(), notaDoGestor.toString());
        assertThat(doZe.toString()).doesNotContain(receb, comprovantePix.toString(), "500.00", "RECEBIMENTO");
        api.getCom(ze.tokenAcesso(), "/api/anexos/" + comprovantePix + "/arquivo").andExpect(status().isNotFound());
        assertThat(ids(lista(gestor, viagem)))
            .containsExactlyInAnyOrder(foto.toString(), notaDoGestor.toString(), comprovantePix.toString());

        // O arquivo volta igual, com cabeçalhos que impedem o navegador de "adivinhar" o tipo ou rodar script.
        byte[] baixado = api.getCom(ze.tokenAcesso(), "/api/anexos/" + foto + "/arquivo").andExpect(status().isOk())
            .andExpect(header().string("Content-Type", "image/jpeg"))
            .andExpect(header().string("X-Content-Type-Options", "nosniff"))
            .andExpect(header().string("Cache-Control", "private, no-store"))
            .andExpect(header().string("Content-Security-Policy", org.hamcrest.Matchers.startsWith("sandbox")))
            .andReturn().getResponse().getContentAsByteArray();
        assertThat(baixado).isEqualTo(JPEG);
        api.getCom(gestor, "/api/anexos/" + comprovantePix + "/arquivo").andExpect(status().isOk())
            .andExpect(header().string("Content-Type", "application/pdf"));

        // Outro motorista não vê nada desta viagem.
        var outro = motorista("Outro Anexo");
        api.getCom(outro.tokenAcesso(), "/api/anexos?viagemId=" + viagem).andExpect(status().isNotFound());
        api.getCom(outro.tokenAcesso(), "/api/anexos/" + foto + "/arquivo").andExpect(status().isNotFound());

        // Remoção: sem apagar; o motorista não remove o do gestor; motivo obrigatório; some das listas e do download.
        api.postCom(ze.tokenAcesso(), "/api/anexos/" + notaDoGestor + "/remover", Map.of("motivo", "Não é meu"))
            .andExpect(status().isForbidden());
        api.postCom(ze.tokenAcesso(), "/api/anexos/" + foto + "/remover", Map.of("motivo", "x"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.codigo").value("MOTIVO_OBRIGATORIO"));
        api.postCom(ze.tokenAcesso(), "/api/anexos/" + foto + "/remover", Map.of("motivo", "Foto tremida"))
            .andExpect(status().isNoContent());
        assertThat(ids(lista(ze.tokenAcesso(), viagem))).containsExactly(notaDoGestor.toString());
        api.getCom(gestor, "/api/anexos/" + foto + "/arquivo").andExpect(status().isNotFound());
        assertThat(jdbc.sql("SELECT motivo_remocao FROM anexos WHERE id = :id").param("id", foto)
            .query(String.class).single()).isEqualTo("Foto tremida");
        assertThat(DriveFalso.ARQUIVOS).containsKey(driveId);                 // o arquivo continua guardado
        assertThat(jdbc.sql("SELECT string_agg(operacao, ',' ORDER BY data_servidor, operacao) FROM auditoria "
                + "WHERE entidade = 'ANEXO' AND entidade_id = :id").param("id", foto).query(String.class).single())
            .isEqualTo("ENVIO,REMOCAO");
    }

    @Test
    void fotoDoTamanhoDeUmCelularPassaPeloLimiteDoCorpo() throws Exception {
        // Defeito visto em produção em 09/12/2026: o filtro LimiteDoCorpo (64 KB para as rotas comuns) recusava
        // com 413 as fotos de celular (177 KB e 488 KB). O limite do anexo é o do multipart (5 MB por arquivo).
        var m = motorista("Motorista Foto Grande");
        String viagem = viagemIniciada(m);
        String d = despesa(m.tokenAcesso(), "/api/motorista/viagens/", viagem, "COMBUSTIVEL", "500.00");
        byte[] grande = bytes(new int[] {0xFF, 0xD8, 0xFF, 0xE0}, "x".repeat(500 * 1024));
        // O MockMvc não declara o Content-Length do multipart (o filtro então via -1 e deixava passar, e por isso o
        // defeito não apareceu nos testes da 10.8a). Aqui o corpo é declarado como no servidor de verdade.
        mvc.perform(multipart("/api/anexos")
                .file(new MockMultipartFile("arquivo", "IMG_0741.jpg", "image/jpeg", grande))
                .param("id", UUID.randomUUID().toString()).param("alvo", "DESPESA").param("alvoId", d)
                .header("Authorization", "Bearer " + m.tokenAcesso())
                .with(pedido -> {
                    pedido.setContent(new byte[grande.length + 512]);
                    return pedido;
                }))
            .andExpect(status().isCreated());
    }

    @Test
    void driveForaDoArLimiteEDesligado() throws Exception {
        var m = motorista("Motorista Limite");
        String viagem = viagemIniciada(m);
        String d = despesa(m.tokenAcesso(), "/api/motorista/viagens/", viagem, "ALIMENTACAO", "35.00");

        // Drive fora do ar: 503 e nada gravado (o aparelho tenta de novo).
        DriveFalso.FORA_DO_AR.set(true);
        UUID id = UUID.randomUUID();
        enviar(m.tokenAcesso(), id, "DESPESA", d, "a.jpg", JPEG).andExpect(status().isServiceUnavailable())
            .andExpect(jsonPath("$.codigo").value("ARMAZENAMENTO_INDISPONIVEL"));
        assertThat(jdbc.sql("SELECT count(*) FROM anexos WHERE id = :id").param("id", id).query(Long.class).single())
            .isZero();
        DriveFalso.FORA_DO_AR.set(false);

        // Até 10 por lançamento.
        for (int i = 0; i < 10; i++) {
            enviar(m.tokenAcesso(), UUID.randomUUID(), "DESPESA", d, "f" + i + ".jpg", bytes(
                new int[] {0xFF, 0xD8, 0xFF}, "foto " + i)).andExpect(status().isCreated());
        }
        enviar(m.tokenAcesso(), UUID.randomUUID(), "DESPESA", d, "f11.jpg", JPEG)
            .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.codigo").value("LIMITE_DE_ANEXOS"));

        // Sem as credenciais do Drive: a lista diz que está desligado e o envio é recusado com o motivo.
        DriveFalso.ATIVO.set(false);
        assertThat(lista(m.tokenAcesso(), viagem).get("ativo").asBoolean()).isFalse();
        enviar(m.tokenAcesso(), UUID.randomUUID(), "DESPESA", d, "a.jpg", JPEG)
            .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.codigo").value("ANEXOS_DESLIGADOS"));

        // Sem login: 401.
        mvc.perform(get("/api/anexos?viagemId=" + viagem)).andExpect(status().isUnauthorized());
    }

    // ---------------------------------------------------------------------------------------------------------

    private ResultActions enviar(String token, UUID id, String alvo, String alvoId, String nome, byte[] conteudo)
        throws Exception {
        return mvc.perform(multipart("/api/anexos")
            .file(new MockMultipartFile("arquivo", nome, "image/jpeg", conteudo))
            .param("id", id.toString()).param("alvo", alvo).param("alvoId", alvoId)
            .header("Authorization", "Bearer " + token));
    }

    private JsonNode lista(String token, String viagem) throws Exception {
        return api.ler(api.getCom(token, "/api/anexos?viagemId=" + viagem).andExpect(status().isOk()));
    }

    private static List<String> ids(JsonNode lista) {
        return lista.get("anexos").valueStream().map(a -> a.get("id").asString()).toList();
    }

    private ClienteApi.Sessao motorista(String nome) throws Exception {
        String email = ClienteApi.emailUnico("motorista-anexo");
        api.cadastrar(nome, email, ClienteApi.SENHA, ClienteApi.ipUnico()).andExpect(status().isCreated());
        UUID id = jdbc.sql("SELECT id FROM usuarios WHERE email = :e").param("e", email).query(UUID.class).single();
        api.postCom(gestor, "/api/gestor/usuarios/" + id + "/aprovar", null).andExpect(status().isOk());
        return api.entrar(email, ClienteApi.SENHA);
    }

    private String viagemIniciada(ClienteApi.Sessao m) throws Exception {
        Map<String, Object> cam = new LinkedHashMap<>();
        cam.put("placa", Cenario.placaAleatoria());
        cam.put("modelo", "Volvo FH");
        cam.put("ano", 2021);
        cam.put("capacidadeKg", "25000.00");
        cam.put("kmAtual", 100_000);
        String caminhao = api.ler(api.postCom(gestor, "/api/gestor/caminhoes", cam).andExpect(status().isCreated()))
            .get("id").asString();
        String viagem = api.ler(api.postCom(gestor, "/api/gestor/viagens", Cenario.dadosViagem(m.usuarioId(), caminhao,
            "8000.00")).andExpect(status().isCreated())).get("viagem").get("id").asString();
        api.postCom(m.tokenAcesso(), "/api/motorista/viagens/" + viagem + "/iniciar",
            Map.of("kmInicial", 100_000, "dataSaida", Cenario.hoje().toString())).andExpect(status().isOk());
        return viagem;
    }

    private String despesa(String token, String rota, String viagem, String categoria, String valor) throws Exception {
        return api.ler(api.postCom(token, rota + viagem + "/despesas",
            Map.of("categoria", categoria, "valor", valor, "data", Cenario.hoje().toString()))
            .andExpect(status().isCreated())).get("despesa").get("id").asString();
    }

    private String recebimento(String viagem) throws Exception {
        return api.ler(api.postCom(gestor, "/api/gestor/viagens/" + viagem + "/recebimentos",
            Map.of("valor", "3000.00", "data", Cenario.hoje().toString(), "forma", "PIX"))
            .andExpect(status().isCreated())).get("id").asString();
    }

    private static byte[] bytes(int[] cabeca, String resto) {
        byte[] r = Arrays.copyOf(new byte[0], cabeca.length + resto.length());
        for (int i = 0; i < cabeca.length; i++) {
            r[i] = (byte) cabeca[i];
        }
        System.arraycopy(resto.getBytes(StandardCharsets.US_ASCII), 0, r, cabeca.length, resto.length());
        return r;
    }
}
