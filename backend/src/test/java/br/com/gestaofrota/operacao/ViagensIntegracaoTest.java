package br.com.gestaofrota.operacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.gestaofrota.PostgresTeste;
import br.com.gestaofrota.RelogioDeTeste;
import br.com.gestaofrota.usuarios.ClienteApi;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;

/**
 * Caminhões e viagens pela API real com PostgreSQL real (docs/TESTES.md: regras C, V, K; contrato do motorista;
 * concorrência). Contexto próprio ({@code teste.banco=operacao}) compartilhado com {@link FinanceiroIntegracaoTest}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresTeste.class, RelogioDeTeste.Config.class})
@TestPropertySource(properties = "teste.banco=operacao")
class ViagensIntegracaoTest {

    /** API.md §5.2: as ÚNICAS chaves que o motorista pode receber numa viagem. */
    static final Set<String> CHAVES_MOTORISTA = Set.of("id", "versao", "status", "caminhao", "cliente", "origem",
        "destino", "carga", "pesoKg", "kmInicial", "kmFinal", "dataSaida", "dataChegada", "observacoes",
        "observacoesFinalizacao", "coletaLocal", "coletaEndereco", "coletaInfo", "entregaLocal", "entregaEndereco",
        "entregaInfo", "dataPrevistaEntrega", "encerradaEm");

    /** Nomes que não podem aparecer em NENHUM nível de NENHUMA resposta ao motorista. */
    static final Set<String> PROIBIDAS_MOTORISTA = Set.of("valorFrete", "frete", "totalDespesas", "totalRecebido",
        "recebido", "recebimentos", "lucro", "margem", "detalhes", "motivoCancelamento", "motorista",
        "valorCarga", "outrosValores", "outrosValoresDescricao");

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    Cenario c;
    ClienteApi api;

    @BeforeEach
    void preparar() {
        c = new Cenario(mvc, jdbc);
        api = c.api;
    }

    // ---------------------------------------------------------------- caminhões (C1–C5)

    @Test
    void placaENormalizadaEDuplicadaDa409() throws Exception {
        String placa = Cenario.placaAleatoria();
        var corpo = new java.util.HashMap<String, Object>(Map.of("placa", placa.toLowerCase().substring(0, 3) + "-"
            + placa.substring(3), "modelo", "Volvo FH", "ano", 2019, "capacidadeKg", "30000.00"));
        api.postCom(c.gestor(), "/api/gestor/caminhoes", corpo).andExpect(status().isCreated())
            .andExpect(jsonPath("$.placa").value(placa));
        corpo.put("placa", placa);
        api.postCom(c.gestor(), "/api/gestor/caminhoes", corpo).andExpect(status().isConflict())
            .andExpect(jsonPath("$.codigo").value("PLACA_JA_CADASTRADA"));
    }

    @Test
    void caminhaoRecusaDadosInvalidos() throws Exception {
        var base = Map.<String, Object>of("modelo", "Volvo FH", "ano", 2019, "capacidadeKg", "30000.00");
        var placaRuim = new java.util.HashMap<>(base);
        placaRuim.put("placa", "AB12345");
        api.postCom(c.gestor(), "/api/gestor/caminhoes", placaRuim).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.codigo").value("PLACA_INVALIDA"));
        var capacidadeComVirgula = new java.util.HashMap<>(base);
        capacidadeComVirgula.put("placa", Cenario.placaAleatoria());
        capacidadeComVirgula.put("capacidadeKg", "30000,00");
        api.postCom(c.gestor(), "/api/gestor/caminhoes", capacidadeComVirgula).andExpect(status().isBadRequest());
    }

    @Test
    void edicaoComVersaoAntigaDa409() throws Exception {
        JsonNode cam = c.caminhao(null);
        String id = cam.get("id").asString();
        var edicao = new java.util.HashMap<String, Object>(Map.of("placa", cam.get("placa").asString(),
            "modelo", "Modelo novo", "ano", 2021, "capacidadeKg", "26000.00", "versao", 0));
        api.patchCom(c.gestor(), "/api/gestor/caminhoes/" + id, edicao).andExpect(status().isOk());
        api.patchCom(c.gestor(), "/api/gestor/caminhoes/" + id, edicao).andExpect(status().isConflict())
            .andExpect(jsonPath("$.codigo").value("VERSAO_DESATUALIZADA"));
    }

    @Test
    void naoDesativaCaminhaoEmViagemENaoCriaViagemComCaminhaoInativo() throws Exception {
        var m = c.motorista("Motorista C5");
        JsonNode v = c.viagem(m, "5000.00").get("viagem");
        String cam = v.get("caminhao").get("id").asString();
        c.iniciar(m, v.get("id").asString(), 100_000);
        api.postCom(c.gestor(), "/api/gestor/caminhoes/" + cam + "/desativar", null)
            .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.codigo").value("CAMINHAO_EM_VIAGEM"));

        String outro = c.caminhao(null).get("id").asString();
        api.postCom(c.gestor(), "/api/gestor/caminhoes/" + outro + "/desativar", null).andExpect(status().isOk());
        api.postCom(c.gestor(), "/api/gestor/viagens", Cenario.dadosViagem(c.motorista("M2").usuarioId(), outro,
            "100.00")).andExpect(status().isUnprocessableContent())
            .andExpect(jsonPath("$.codigo").value("CAMINHAO_INATIVO"));
    }

    // ---------------------------------------------------------------- ciclo completo

    @Test
    void cicloCompletoComAvisosKmEHistorico() throws Exception {
        var m = c.motorista("Motorista Ciclo");
        String cam = c.caminhao(100_000).get("id").asString();
        var dados = Cenario.dadosViagem(m.usuarioId(), cam, "10000.00");
        dados.put("pesoKg", "26000.00"); // acima da capacidade (25000): aviso, não bloqueio (V3)
        JsonNode criada = api.ler(api.postCom(c.gestor(), "/api/gestor/viagens", dados)
            .andExpect(status().isCreated()));
        assertThat(criada.get("avisos").toString()).contains("PESO_ACIMA_DA_CAPACIDADE");
        String id = criada.get("viagem").get("id").asString();
        assertThat(criada.get("viagem").get("status").asString()).isEqualTo("PLANEJADA");

        api.postCom(m.tokenAcesso(), "/api/motorista/viagens/" + id + "/iniciar",
                Map.of("kmInicial", 100_050, "dataSaida", Cenario.hoje().plusDays(1).toString()))
            .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.codigo").value("DATA_NO_FUTURO"));
        // KM 100050 com o último conhecido 100000: KM_DIVERGENTE (K1), segue em frente.
        JsonNode inicio = api.ler(api.postCom(m.tokenAcesso(), "/api/motorista/viagens/" + id + "/iniciar",
            Map.of("kmInicial", 100_050, "dataSaida", Cenario.hoje().toString())).andExpect(status().isOk()));
        assertThat(inicio.get("avisos").toString()).contains("KM_DIVERGENTE");
        assertThat(inicio.get("viagem").get("status").asString()).isEqualTo("EM_ANDAMENTO");

        JsonNode alertas = api.ler(api.getCom(c.gestor(), "/api/gestor/alertas-km").andExpect(status().isOk()));
        assertThat(alertas.toString()).contains(id);

        // V1: KM final menor que o inicial.
        api.postCom(m.tokenAcesso(), "/api/motorista/viagens/" + id + "/finalizar",
                Map.of("kmFinal", 100_000, "dataChegada", Cenario.hoje().toString()))
            .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.codigo").value("KM_FINAL_MENOR_QUE_INICIAL"));
        // Data no futuro (horário de Brasília) não é aceita: a previsão tem o campo próprio (correção da 10.5).
        String amanha = Cenario.hoje().plusDays(1).toString();
        api.postCom(m.tokenAcesso(), "/api/motorista/viagens/" + id + "/finalizar",
                Map.of("kmFinal", 101_300, "dataChegada", amanha))
            .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.codigo").value("DATA_NO_FUTURO"));
        c.finalizar(m, id, 101_300);

        JsonNode ficha = api.ler(api.getCom(c.gestor(), "/api/gestor/viagens/" + id).andExpect(status().isOk()));
        assertThat(ficha.get("status").asString()).isEqualTo("CONCLUIDA");
        assertThat(ficha.get("valorFrete").asString()).isEqualTo("10000.00");
        assertThat(ficha.get("kmFinal").asInt()).isEqualTo(101_300);
        JsonNode caminhao = api.ler(api.getCom(c.gestor(), "/api/gestor/caminhoes/" + cam));
        assertThat(caminhao.get("ultimaKmConhecida").asInt()).isEqualTo(101_300);

        // K4: o gestor corrige o KM inicial; o alerta da viagem fecha.
        api.postCom(c.gestor(), "/api/gestor/viagens/" + id + "/corrigir-km",
            Map.of("kmInicial", 100_000, "justificativa", "Motorista digitou errado")).andExpect(status().isOk());
        assertThat(api.ler(api.getCom(c.gestor(), "/api/gestor/alertas-km")).toString()).doesNotContain(id);

        // Frete alterado: aparece para o gestor, nunca para o motorista.
        api.patchCom(c.gestor(), "/api/gestor/viagens/" + id, Map.of("versao", ficha.get("versao").asLong() + 1,
            "valorFrete", "11000.00")).andExpect(status().isOk());
        JsonNode histGestor = api.ler(api.getCom(c.gestor(), "/api/gestor/viagens/" + id + "/historico"));
        JsonNode histMotorista = api.ler(api.getCom(m.tokenAcesso(), "/api/motorista/viagens/" + id + "/historico")
            .andExpect(status().isOk()));
        assertThat(eventos(histGestor)).contains("CRIADA", "INICIADA", "FINALIZADA", "AVISO", "KM_CORRIGIDO",
            "FRETE_ALTERADO");
        assertThat(eventos(histMotorista)).contains("CRIADA", "INICIADA", "FINALIZADA")
            .doesNotContain("FRETE_ALTERADO");
        assertSemChavesProibidas(histMotorista);

        // D-024: as mudanças entram na fila de alterações com o motorista certo.
        assertThat(jdbc.sql("SELECT count(*) FROM alteracoes WHERE entidade = 'VIAGEM' AND entidade_id = :v "
            + "AND motorista_id = :m").param("v", UUID.fromString(id)).param("m", m.usuarioId()).query(Long.class)
            .single()).isGreaterThanOrEqualTo(3);
    }

    // ---------------------------------------------------------------- contrato e permissões (§6)

    @Test
    void motoristaRecebeExatamenteAsChavesDoContratoEmTodasAsRespostas() throws Exception {
        var m = c.motorista("Motorista Contrato");
        String id = c.viagem(m, "7500.00").get("viagem").get("id").asString();

        JsonNode lista = api.ler(api.getCom(m.tokenAcesso(), "/api/motorista/viagens").andExpect(status().isOk()));
        assertThat(lista.size()).isEqualTo(1);
        assertThat(chaves(lista.get(0))).isEqualTo(new TreeSet<>(CHAVES_MOTORISTA));
        assertThat(chaves(lista.get(0).get("caminhao"))).containsExactlyInAnyOrder("placa", "modelo", "ultimaKm");

        JsonNode detalhe = api.ler(api.getCom(m.tokenAcesso(), "/api/motorista/viagens/" + id));
        JsonNode inicio = api.ler(api.postCom(m.tokenAcesso(), "/api/motorista/viagens/" + id + "/iniciar",
            Map.of("kmInicial", 100_000, "dataSaida", Cenario.hoje().toString())).andExpect(status().isOk()));
        assertThat(chaves(inicio)).containsExactlyInAnyOrder("viagem", "avisos");
        assertThat(chaves(inicio.get("viagem"))).isEqualTo(new TreeSet<>(CHAVES_MOTORISTA));
        for (JsonNode resposta : List.of(lista, detalhe, inicio)) {
            assertSemChavesProibidas(resposta);
            assertThat(resposta.toString()).doesNotContain("7500");
        }
    }

    @Test
    void motoristaNaoAlcancaViagemDeOutroNemRotasDoGestor() throws Exception {
        var dono = c.motorista("Dono");
        var intruso = c.motorista("Intruso");
        String id = c.viagem(dono, "3000.00").get("viagem").get("id").asString();

        // V5: 404, exatamente como um ID que não existe.
        api.getCom(intruso.tokenAcesso(), "/api/motorista/viagens/" + id).andExpect(status().isNotFound());
        api.getCom(intruso.tokenAcesso(), "/api/motorista/viagens/" + UUID.randomUUID())
            .andExpect(status().isNotFound());
        api.postCom(intruso.tokenAcesso(), "/api/motorista/viagens/" + id + "/iniciar",
                Map.of("kmInicial", 1, "dataSaida", Cenario.hoje().toString()))
            .andExpect(status().isNotFound());
        api.getCom(intruso.tokenAcesso(), "/api/motorista/viagens/" + id + "/historico")
            .andExpect(status().isNotFound());
        assertThat(api.ler(api.getCom(intruso.tokenAcesso(), "/api/motorista/viagens")).size()).isZero();

        api.getCom(dono.tokenAcesso(), "/api/gestor/viagens").andExpect(status().isForbidden());
        api.getCom(dono.tokenAcesso(), "/api/gestor/viagens/" + id).andExpect(status().isForbidden());
        api.postCom(dono.tokenAcesso(), "/api/gestor/viagens", Map.of()).andExpect(status().isForbidden());
    }

    @Test
    void gestorIniciaEmNomeDoMotoristaSoComJustificativa() throws Exception {
        var m = c.motorista("Sem Sinal");
        String id = c.viagem(m, "2000.00").get("viagem").get("id").asString();
        String url = "/api/gestor/viagens/" + id + "/iniciar";
        api.postCom(c.gestor(), url, Map.of("km", 100_000, "data", Cenario.hoje().toString()))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.codigo").value("JUSTIFICATIVA_OBRIGATORIA"));
        api.postCom(c.gestor(), url, Map.of("km", 100_000, "data", Cenario.hoje().toString(),
            "justificativa", "Motorista ligou da estrada sem internet")).andExpect(status().isOk())
            .andExpect(jsonPath("$.viagem.status").value("EM_ANDAMENTO"))
            .andExpect(jsonPath("$.viagem.valorFrete").value("2000.00"));
    }

    // ---------------------------------------------------------------- cancelamento (V12, D-023)

    @Test
    void cancelamentoExigeMotivoENaoValeParaViagemConcluida() throws Exception {
        var m = c.motorista("Cancelamentos");
        String planejada = c.viagem(m, "1000.00").get("viagem").get("id").asString();
        api.postCom(c.gestor(), "/api/gestor/viagens/" + planejada + "/cancelar", Map.of("motivo", "ok"))
            .andExpect(status().isBadRequest());
        api.postCom(c.gestor(), "/api/gestor/viagens/" + planejada + "/cancelar",
                Map.of("motivo", "Cliente desistiu da carga"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.viagem.status").value("CANCELADA"));
        api.postCom(m.tokenAcesso(), "/api/motorista/viagens/" + planejada + "/iniciar",
                Map.of("kmInicial", 1, "dataSaida", Cenario.hoje().toString()))
            .andExpect(status().isUnprocessableContent());

        String concluida = c.viagem(m, "1000.00").get("viagem").get("id").asString();
        c.iniciar(m, concluida, 100_000);
        c.finalizar(m, concluida, 100_500);
        api.postCom(c.gestor(), "/api/gestor/viagens/" + concluida + "/cancelar",
                Map.of("motivo", "Tentando cancelar concluída"))
            .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.codigo").value("TRANSICAO_INVALIDA"));
    }

    @Test
    void bancoRecusaExclusaoFisicaDeViagem() throws Exception {
        var m = c.motorista("Exclusão");
        UUID id = UUID.fromString(c.viagem(m, "1000.00").get("viagem").get("id").asString());
        assertThatThrownBy(() -> jdbc.sql("DELETE FROM viagens WHERE id = :id").param("id", id).update())
            .hasMessageContaining("exclus");
        assertThatThrownBy(() -> jdbc.sql("UPDATE historico_viagens SET evento = 'AVISO' WHERE viagem_id = :id")
            .param("id", id).update()).isNotNull();
    }

    // ---------------------------------------------------------------- V8/V9 e concorrência

    @Test
    void caminhaoEMotoristaSoTemUmaViagemEmAndamento() throws Exception {
        var m1 = c.motorista("Primeiro");
        var m2 = c.motorista("Segundo");
        String cam = c.caminhao(100_000).get("id").asString();
        String v1 = viagemCom(m1, cam);
        String v2 = viagemCom(m2, cam);
        c.iniciar(m1, v1, 100_000);
        api.postCom(m2.tokenAcesso(), "/api/motorista/viagens/" + v2 + "/iniciar",
                Map.of("kmInicial", 100_000, "dataSaida", Cenario.hoje().toString()))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.codigo").value("CAMINHAO_EM_USO"));

        String outraDoM1 = c.viagem(m1, "100.00").get("viagem").get("id").asString();
        api.postCom(m1.tokenAcesso(), "/api/motorista/viagens/" + outraDoM1 + "/iniciar",
                Map.of("kmInicial", 100_000, "dataSaida", Cenario.hoje().toString()))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.codigo").value("MOTORISTA_EM_VIAGEM"));
    }

    /** Dois motoristas apertam "Iniciar" ao mesmo tempo com o mesmo caminhão: exatamente um consegue. */
    @Test
    void doisIniciosSimultaneosComOMesmoCaminhaoSoUmVence() throws Exception {
        String cam = c.caminhao(100_000).get("id").asString();
        List<ClienteApi.Sessao> motoristas = new ArrayList<>();
        List<String> viagens = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            var m = c.motorista("Corrida " + i);
            motoristas.add(m);
            viagens.add(viagemCom(m, cam));
        }
        List<Integer> status = juntos(4, i -> api.postCom(motoristas.get(i).tokenAcesso(),
                "/api/motorista/viagens/" + viagens.get(i) + "/iniciar",
                Map.of("kmInicial", 100_000, "dataSaida", Cenario.hoje().toString()))
            .andReturn().getResponse().getStatus());
        assertThat(status).filteredOn(s -> s == 200).hasSize(1);
        assertThat(status).filteredOn(s -> s == 409).hasSize(3);
        assertThat(jdbc.sql("SELECT count(*) FROM viagens WHERE caminhao_id = :c AND status = 'EM_ANDAMENTO'")
            .param("c", UUID.fromString(cam)).query(Long.class).single()).isEqualTo(1);
    }

    // ---------------------------------------------------------------- apoio

    private String viagemCom(ClienteApi.Sessao m, String cam) throws Exception {
        return api.ler(api.postCom(c.gestor(), "/api/gestor/viagens", Cenario.dadosViagem(m.usuarioId(), cam,
            "1000.00")).andExpect(status().isCreated())).get("viagem").get("id").asString();
    }

    interface Tarefa<T> {
        T executar(int i) throws Exception;
    }

    static <T> List<T> juntos(int n, Tarefa<T> tarefa) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(n);
        CountDownLatch largada = new CountDownLatch(1);
        try {
            List<Future<T>> futuros = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                int k = i;
                Callable<T> c = () -> {
                    largada.await();
                    return tarefa.executar(k);
                };
                futuros.add(pool.submit(c));
            }
            largada.countDown();
            List<T> r = new ArrayList<>();
            for (Future<T> f : futuros) {
                r.add(f.get());
            }
            return r;
        } finally {
            pool.shutdownNow();
        }
    }

    static Set<String> chaves(JsonNode no) {
        return new TreeSet<>(no.propertyNames());
    }

    static List<String> eventos(JsonNode historico) {
        List<String> r = new ArrayList<>();
        historico.forEach(h -> r.add(h.get("evento").asString()));
        return r;
    }

    /** Varre a resposta INTEIRA, em qualquer profundidade. */
    static void assertSemChavesProibidas(JsonNode no) {
        if (no.isObject()) {
            for (String k : no.propertyNames()) {
                assertThat(PROIBIDAS_MOTORISTA).as("chave proibida para o motorista: " + k).doesNotContain(k);
                assertSemChavesProibidas(no.get(k));
            }
        } else if (no.isArray()) {
            no.forEach(ViagensIntegracaoTest::assertSemChavesProibidas);
        }
    }

    // ---------------------------------------------------------------- Fase 10, etapa 10.1

    @Test
    void observacaoDaFinalizacaoOnlineComLimiteDeTamanho() throws Exception {
        var m = c.motorista("Motorista Observação Online");
        String id = c.viagem(m, "7000.00").get("viagem").get("id").asString();
        c.iniciar(m, id, 100_000);
        String url = "/api/motorista/viagens/" + id + "/finalizar";
        api.postCom(m.tokenAcesso(), url, Map.of("kmFinal", 100_400, "dataChegada", Cenario.hoje().toString(),
                "observacao", "x".repeat(1001)))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.codigo").value("TEXTO_LONGO"));
        JsonNode fim = api.ler(api.postCom(m.tokenAcesso(), url, Map.of("kmFinal", 100_400,
            "dataChegada", Cenario.hoje().toString(), "observacao", "Descarga atrasou 2 h.")).andExpect(status().isOk()));
        assertThat(fim.get("viagem").get("observacoesFinalizacao").asString()).isEqualTo("Descarga atrasou 2 h.");
        assertThat(fim.get("viagem").get("status").asString()).isEqualTo("CONCLUIDA");
    }

    @Test
    void gestorFinalizaEmNomeDoMotoristaComObservacao() throws Exception {
        var m = c.motorista("Motorista Sem Sinal Observação");
        String id = c.viagem(m, "7000.00").get("viagem").get("id").asString();
        c.iniciar(m, id, 100_000);
        JsonNode fim = api.ler(api.postCom(c.gestor(), "/api/gestor/viagens/" + id + "/finalizar", Map.of("km", 100_300,
            "data", Cenario.hoje().toString(), "justificativa", "Ligou da estrada",
            "observacao", "Cliente recebeu com avaria na lona.")).andExpect(status().isOk()));
        assertThat(fim.get("viagem").get("observacoesFinalizacao").asString())
            .isEqualTo("Cliente recebeu com avaria na lona.");
        JsonNode doMotorista = api.ler(api.getCom(m.tokenAcesso(), "/api/motorista/viagens/" + id));
        assertThat(doMotorista.get("observacoesFinalizacao").asString()).isEqualTo("Cliente recebeu com avaria na lona.");
    }

    // ---------------------------------------------------------------- ordem das viagens anteriores (09/12/2026)

    @Test
    void motoristaRecebeOMomentoEmQueAViagemTerminou() throws Exception {
        var m = c.motorista("Motorista Ordem Anteriores");
        String planejada = c.viagem(m, "7000.00").get("viagem").get("id").asString();
        String primeira = c.viagem(m, "7000.00").get("viagem").get("id").asString();
        String segunda = c.viagem(m, "7000.00").get("viagem").get("id").asString();
        for (String id : List.of(primeira, segunda)) {
            c.iniciar(m, id, 100_000);
            api.postCom(m.tokenAcesso(), "/api/motorista/viagens/" + id + "/finalizar", Map.of("kmFinal", 100_400,
                "dataChegada", Cenario.hoje().toString())).andExpect(status().isOk());
        }
        String cancelada = c.viagem(m, "7000.00").get("viagem").get("id").asString();
        api.postCom(c.gestor(), "/api/gestor/viagens/" + cancelada + "/cancelar", Map.of("motivo", "Carga cancelada"))
            .andExpect(status().isOk());

        java.util.function.Function<String, JsonNode> ler = (id) -> {
            try {
                return api.ler(api.getCom(m.tokenAcesso(), "/api/motorista/viagens/" + id).andExpect(status().isOk()))
                    .get("encerradaEm");
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        };
        // Mesmo dia de saída e de chegada: só o momento exato desempata, e a segunda terminou depois da primeira.
        Instant fim1 = Instant.parse(ler.apply(primeira).asString());
        Instant fim2 = Instant.parse(ler.apply(segunda).asString());
        assertThat(fim2).isAfter(fim1);
        assertThat(Instant.parse(ler.apply(cancelada).asString())).isAfter(fim2);
        assertThat(ler.apply(planejada).isNull()).isTrue();
        // O gestor recebe o mesmo momento (ordena a lista "Viagens" dele).
        JsonNode doGestor = api.ler(api.getCom(c.gestor(), "/api/gestor/viagens/" + segunda).andExpect(status().isOk()));
        assertThat(Instant.parse(doGestor.get("encerradaEm").asString())).isEqualTo(fim2);
    }
}
