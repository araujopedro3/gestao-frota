package br.com.gestaofrota.operacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.gestaofrota.PostgresTeste;
import br.com.gestaofrota.RelogioDeTeste;
import br.com.gestaofrota.usuarios.ClienteApi;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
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
 * Sincronização offline (docs/SINCRONIZACAO.md; cenários de docs/TESTES.md §7) pela API real, com PostgreSQL real.
 * Cada teste faz o papel do aparelho: monta operações como o aplicativo montaria e manda pelo push.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresTeste.class, RelogioDeTeste.Config.class})
@TestPropertySource(properties = "teste.banco=operacao")
class SincronizacaoIntegracaoTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    Cenario c;
    ClienteApi api;

    @BeforeEach
    void preparar() {
        c = new Cenario(mvc, jdbc);
        api = c.api;
    }

    // ---------------------------------------------------------------- push

    /** Cenário A: um dia inteiro offline (iniciar, duas despesas, finalizar) chega num lote só. */
    /**
     * Cada página do pull diz para quem ela é. O aparelho recusa gravar no banco de uma pessoa a página de outra
     * (abas que dividem o cookie; correção da 10.5).
     */
    @Test
    void pullDizParaQuemEAPagina() throws Exception {
        var m = c.motorista("Dono do Pull");
        var g = c.gestorNoAparelho();
        assertThat(api.ler(api.getCom(m.tokenAcesso(), "/api/sync/pull").andExpect(status().isOk()))
            .get("usuarioId").asString()).isEqualTo(m.usuarioId().toString());
        assertThat(api.ler(api.getCom(g.tokenAcesso(), "/api/sync/pull").andExpect(status().isOk()))
            .get("usuarioId").asString()).isEqualTo(g.usuarioId().toString());
    }

    @Test
    void diaInteiroOfflineEntraEmUmLote() throws Exception {
        var m = c.motorista("Offline A");
        String viagem = c.viagem(m, "8000.00").get("viagem").get("id").asString();

        var iniciar = op(m, "INICIAR_VIAGEM", "VIAGEM", viagem, Map.of("kmInicial", 100_000,
            "dataSaida", Cenario.hoje().toString()));
        var diesel = despesa(m, viagem, "COMBUSTIVEL", "1250.40", "310.5", iniciar);
        var pedagio = despesa(m, viagem, "PEDAGIO", "87.30", null, iniciar);
        var finalizar = op(m, "FINALIZAR_VIAGEM", "VIAGEM", viagem, Map.of("kmFinal", 100_950,
            "dataChegada", Cenario.hoje().toString()), iniciar, diesel, pedagio);

        JsonNode r = push(m, iniciar, diesel, pedagio, finalizar);
        for (JsonNode res : r) {
            assertThat(res.get("situacao").asString()).as(res.toString()).isEqualTo("ACEITA");
            assertThat(res.has("repetida")).isFalse();
        }
        JsonNode ficha = api.ler(api.getCom(m.tokenAcesso(), "/api/motorista/viagens/" + viagem));
        assertThat(ficha.get("status").asString()).isEqualTo("CONCLUIDA");
        assertThat(ficha.get("kmFinal").asInt()).isEqualTo(100_950);
        JsonNode despesas = api.ler(api.getCom(m.tokenAcesso(), "/api/motorista/viagens/" + viagem + "/despesas"));
        assertThat(despesas).hasSize(2);
        // O ID da despesa é o que o aparelho gerou: é assim que o aparelho reconhece a despesa depois, no pull.
        assertThat(ids(despesas)).containsExactlyInAnyOrder(diesel.get("entidadeId").toString(),
            pedagio.get("entidadeId").toString());
        assertThat(contar("operacoes_processadas WHERE usuario_id = '" + m.usuarioId() + "'")).isEqualTo(4);
    }

    /**
     * Cenário B: a conexão caiu depois de o servidor gravar, e o aparelho reenvia o lote inteiro. Nada é gravado
     * duas vezes, e as já processadas voltam marcadas como repetidas. "1250.4" e "1250.40" contam como iguais.
     */
    @Test
    void reenvioDoLoteNaoDuplicaNada() throws Exception {
        var m = c.motorista("Offline B");
        String viagem = c.viagem(m, "8000.00").get("viagem").get("id").asString();
        var iniciar = op(m, "INICIAR_VIAGEM", "VIAGEM", viagem, Map.of("kmInicial", 100_000,
            "dataSaida", Cenario.hoje().toString()));
        var diesel = despesa(m, viagem, "COMBUSTIVEL", "1250.40", "310.500", iniciar);
        push(m, iniciar, diesel);

        // O mesmo conteúdo, escrito de outro jeito pelo aparelho (zeros e ordem das chaves).
        Map<String, Object> dadosReescritos = new LinkedHashMap<>(dados(diesel));
        dadosReescritos.put("valor", "1250.4");
        dadosReescritos.put("litros", "310.5");
        var dieselDeNovo = new LinkedHashMap<>(diesel);
        dieselDeNovo.put("dados", dadosReescritos);
        var pedagio = despesa(m, viagem, "PEDAGIO", "40.00", null, iniciar);

        JsonNode r = push(m, iniciar, dieselDeNovo, pedagio);
        assertThat(r.get(0).get("repetida").asBoolean()).isTrue();
        assertThat(r.get(1).get("repetida").asBoolean()).as(r.get(1).toString()).isTrue();
        assertThat(r.get(2).has("repetida")).isFalse();
        assertThat(r.get(2).get("situacao").asString()).isEqualTo("ACEITA");
        assertThat(contar("despesas WHERE viagem_id = '" + viagem + "'")).isEqualTo(2);
        assertThat(contar("historico_viagens WHERE viagem_id = '" + viagem + "' AND evento = 'INICIADA'")).isEqualTo(1);
    }

    /** §3.4: despesa que depende de um início ainda não recebido espera; nada é gravado até o início chegar. */
    @Test
    void dependenciaPendenteAdiaSemGravar() throws Exception {
        var m = c.motorista("Offline Adiada");
        String viagem = c.viagem(m, "5000.00").get("viagem").get("id").asString();
        var iniciar = op(m, "INICIAR_VIAGEM", "VIAGEM", viagem, Map.of("kmInicial", 100_000,
            "dataSaida", Cenario.hoje().toString()));
        var diesel = despesa(m, viagem, "COMBUSTIVEL", "500.00", "120", iniciar);

        JsonNode r = push(m, diesel);
        assertThat(r.get(0).get("situacao").asString()).isEqualTo("ADIADA");
        assertThat(r.get(0).get("codigo").asString()).isEqualTo("DEPENDENCIA_PENDENTE");
        assertThat(contar("operacoes_processadas WHERE operacao_id = '" + diesel.get("id") + "'")).isZero();

        // Na mesma rodada a ordem do lote resolve: o início vem antes e libera a despesa.
        r = push(m, iniciar, diesel);
        assertThat(r.get(0).get("situacao").asString()).isEqualTo("ACEITA");
        assertThat(r.get(1).get("situacao").asString()).isEqualTo("ACEITA");
    }

    /**
     * Cenário E (decisão da Fase 5): o gestor finalizou enquanto o motorista estava offline. Com os mesmos valores
     * é o mesmo fato e é aceito sem efeito; com valores diferentes vira pendência do motorista, explicando o que
     * ficou registrado. O registro do gestor não é sobrescrito.
     */
    @Test
    void finalizacaoJaFeitaPeloGestor() throws Exception {
        var m = c.motorista("Offline E");
        String viagem = c.viagem(m, "5000.00").get("viagem").get("id").asString();
        c.iniciar(m, viagem, 100_000);
        api.postCom(c.gestor(), "/api/gestor/viagens/" + viagem + "/finalizar", Map.of("km", 100_800,
            "data", Cenario.hoje().toString(), "justificativa", "Motorista sem sinal, avisou por telefone"))
            .andExpect(status().isOk());

        var igual = op(m, "FINALIZAR_VIAGEM", "VIAGEM", viagem, Map.of("kmFinal", 100_800,
            "dataChegada", Cenario.hoje().toString()));
        var diferente = op(m, "FINALIZAR_VIAGEM", "VIAGEM", viagem, Map.of("kmFinal", 100_750,
            "dataChegada", Cenario.hoje().toString()));
        JsonNode r = push(m, igual, diferente);

        assertThat(r.get(0).get("situacao").asString()).isEqualTo("ACEITA");
        // Fase 6: valores diferentes viram CONFLITO só no campo que diverge (o KM; a data é a mesma), para o gestor
        // decidir. Até lá, fica o que o gestor registrou.
        assertThat(r.get(1).get("situacao").asString()).isEqualTo("CONFLITO");
        assertThat(r.get(1).get("conflitos")).hasSize(1);
        JsonNode ficha = api.ler(api.getCom(m.tokenAcesso(), "/api/motorista/viagens/" + viagem));
        assertThat(ficha.get("kmFinal").asInt()).isEqualTo(100_800);
        assertThat(contar("historico_viagens WHERE viagem_id = '" + viagem + "' AND evento = 'FINALIZADA'")).isEqualTo(1);
        assertThat(contar("conflitos WHERE entidade_id = '" + viagem + "' AND campo = 'kmFinal' "
            + "AND valor_servidor #>> '{}' = '100800' AND valor_proposto #>> '{}' = '100750' AND valor_base IS NULL"))
            .isEqualTo(1);
    }

    /** Despesa lançada offline numa viagem que o gestor cancelou: recusa com o que fazer. */
    @Test
    void despesaEmViagemCanceladaVaiParaPendencias() throws Exception {
        var m = c.motorista("Offline Cancelada");
        String viagem = c.viagem(m, "5000.00").get("viagem").get("id").asString();
        api.postCom(c.gestor(), "/api/gestor/viagens/" + viagem + "/cancelar", Map.of("motivo", "Cliente desistiu"))
            .andExpect(status().isOk());

        JsonNode r = push(m, despesa(m, viagem, "ALIMENTACAO", "45.00", null));
        assertThat(r.get(0).get("situacao").asString()).isEqualTo("REJEITADA");
        assertThat(r.get(0).get("codigo").asString()).isEqualTo("VIAGEM_CANCELADA");
        assertThat(r.get(0).get("mensagem").asString()).contains("cancelada pelo gestor");
        assertThat(r.get(0).get("sugestao").asString()).isNotBlank();
        assertThat(contar("despesas WHERE viagem_id = '" + viagem + "'")).isZero();
        assertThat(contar("operacoes_processadas WHERE usuario_id = '" + m.usuarioId()
            + "' AND status_processamento = 'REJEITADA' AND dados IS NOT NULL")).isEqualTo(1);
    }

    /** Cenário H: mesmo ID, outro conteúdo. Nada muda, a resposta diz o motivo e a tentativa fica na auditoria. */
    @Test
    void mesmoIdComOutroConteudoNaoExecuta() throws Exception {
        var m = c.motorista("Offline H");
        String viagem = c.viagem(m, "5000.00").get("viagem").get("id").asString();
        c.iniciar(m, viagem, 100_000);
        var diesel = despesa(m, viagem, "COMBUSTIVEL", "300.00", "70");
        push(m, diesel);

        var adulterada = new LinkedHashMap<>(diesel);
        Map<String, Object> outros = new LinkedHashMap<>(dados(diesel));
        outros.put("valor", "3000.00");
        adulterada.put("dados", outros);
        JsonNode r = push(m, adulterada);

        assertThat(r.get(0).get("situacao").asString()).isEqualTo("REJEITADA");
        assertThat(r.get(0).get("codigo").asString()).isEqualTo("CONTEUDO_DIVERGENTE");
        assertThat(jdbc.sql("SELECT valor::text FROM despesas WHERE id = :id")
            .param("id", UUID.fromString(diesel.get("entidadeId").toString())).query(String.class).single())
            .isEqualTo("300.00");
        assertThat(contar("auditoria WHERE entidade_id = '" + diesel.get("id") + "' AND operacao = 'CONTEUDO_DIVERGENTE'"))
            .isEqualTo(1);
    }

    /** Cenário I: operação "em nome" de outro usuário ou criada em outro aparelho é recusada e auditada. */
    @Test
    void identidadeVemDoTokenNaoDoCorpo() throws Exception {
        var m = c.motorista("Offline I");
        var outro = c.motorista("Outro I");
        String viagem = c.viagem(outro, "5000.00").get("viagem").get("id").asString();

        var emNomeDeOutro = op(m, "INICIAR_VIAGEM", "VIAGEM", viagem, Map.of("kmInicial", 100_000,
            "dataSaida", Cenario.hoje().toString()));
        emNomeDeOutro.put("usuarioId", outro.usuarioId().toString());
        var deOutroAparelho = op(m, "INICIAR_VIAGEM", "VIAGEM", viagem, Map.of("kmInicial", 100_000,
            "dataSaida", Cenario.hoje().toString()));
        deOutroAparelho.put("dispositivoId", UUID.randomUUID().toString());
        // Com a identidade certa, mas a viagem é de outro: some como se não existisse (V5).
        var viagemDeOutro = op(m, "INICIAR_VIAGEM", "VIAGEM", viagem, Map.of("kmInicial", 100_000,
            "dataSaida", Cenario.hoje().toString()));

        JsonNode r = push(m, emNomeDeOutro, deOutroAparelho, viagemDeOutro);
        assertThat(r.get(0).get("codigo").asString()).isEqualTo("IDENTIDADE_INVALIDA");
        assertThat(r.get(1).get("codigo").asString()).isEqualTo("IDENTIDADE_INVALIDA");
        assertThat(r.get(2).get("situacao").asString()).isEqualTo("REJEITADA");
        assertThat(r.get(2).get("codigo").asString()).isEqualTo("NAO_ENCONTRADO");
        assertThat(api.ler(api.getCom(c.gestor(), "/api/gestor/viagens/" + viagem)).get("status").asString())
            .isEqualTo("PLANEJADA");
        assertThat(contar("auditoria WHERE usuario_id = '" + m.usuarioId() + "' AND operacao = 'IDENTIDADE_INVALIDA'"))
            .isEqualTo(2);
    }

    /**
     * Cenário K: correção por campo. O gestor mudou a descrição enquanto o motorista corrigia o valor: os dois
     * valem. Se o gestor tivesse mudado o MESMO campo para outro valor, a correção do motorista é recusada.
     */
    @Test
    void correcaoPorCampoComValorBase() throws Exception {
        var m = c.motorista("Offline K");
        String viagem = c.viagem(m, "5000.00").get("viagem").get("id").asString();
        c.iniciar(m, viagem, 100_000);
        var diesel = despesa(m, viagem, "COMBUSTIVEL", "300.00", "70");
        push(m, diesel);
        String despesa = diesel.get("entidadeId").toString();

        corrigirComoGestor(despesa, "300.00", "Posto Graal km 120");
        var corrigeValor = op(m, "CORRIGIR_DESPESA", "DESPESA", despesa, Map.of("campos",
            Map.of("valor", Map.of("base", "300.00", "novo", "320.00"))));
        assertThat(push(m, corrigeValor).get(0).get("situacao").asString()).isEqualTo("ACEITA");
        JsonNode atual = despesaAtual(m, viagem, despesa);
        assertThat(atual.get("valor").asString()).isEqualTo("320.00");
        assertThat(atual.get("descricao").asString()).isEqualTo("Posto Graal km 120");

        corrigirComoGestor(despesa, "350.00", "Posto Graal km 120");
        var conflitante = op(m, "CORRIGIR_DESPESA", "DESPESA", despesa, Map.of("campos",
            Map.of("valor", Map.of("base", "320.00", "novo", "330.00"))));
        JsonNode r = push(m, conflitante);
        // Fase 6: terceiro valor no mesmo campo vira CONFLITO (antes, recusa DESPESA_ALTERADA); o servidor mantém 350.
        assertThat(r.get(0).get("situacao").asString()).isEqualTo("CONFLITO");
        assertThat(r.get(0).get("conflitos")).hasSize(1);
        assertThat(despesaAtual(m, viagem, despesa).get("valor").asString()).isEqualTo("350.00");

        // Cancelar o que já foi cancelado (por outra pessoa) é o mesmo efeito: aceito sem mudar nada.
        api.postCom(c.gestor(), "/api/gestor/despesas/" + despesa + "/cancelar", Map.of("motivo", "Nota duplicada"))
            .andExpect(status().isOk());
        var cancelar = op(m, "CANCELAR_DESPESA", "DESPESA", despesa, Map.of("motivo", "Lancei errado"));
        assertThat(push(m, cancelar).get(0).get("situacao").asString()).isEqualTo("ACEITA");
        assertThat(despesaAtual(m, viagem, despesa).get("motivoCancelamento").asString()).isEqualTo("Nota duplicada");
    }

    /** Duas requisições com a MESMA operação ao mesmo tempo: um efeito só, e as duas respostas dizem ACEITA. */
    @Test
    void mesmaOperacaoAoMesmoTempoTemUmEfeito() throws Exception {
        var m = c.motorista("Offline Corrida");
        String viagem = c.viagem(m, "5000.00").get("viagem").get("id").asString();
        c.iniciar(m, viagem, 100_000);
        var diesel = despesa(m, viagem, "COMBUSTIVEL", "200.00", "50");

        var pool = Executors.newFixedThreadPool(4);
        try {
            CountDownLatch largada = new CountDownLatch(1);
            List<Callable<JsonNode>> tarefas = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                tarefas.add(() -> {
                    largada.await();
                    return push(m, diesel).get(0);
                });
            }
            var futuros = tarefas.stream().map(pool::submit).toList();
            largada.countDown();
            int repetidas = 0;
            for (var f : futuros) {
                JsonNode r = f.get();
                assertThat(r.get("situacao").asString()).as(r.toString()).isEqualTo("ACEITA");
                repetidas += r.has("repetida") ? 1 : 0;
            }
            assertThat(repetidas).isEqualTo(3);
        } finally {
            pool.shutdownNow();
        }
        assertThat(contar("despesas WHERE viagem_id = '" + viagem + "'")).isEqualTo(1);
    }

    @Test
    void loteGrandeETipoDesconhecido() throws Exception {
        var m = c.motorista("Offline Limites");
        List<Map<String, Object>> muitas = new ArrayList<>();
        for (int i = 0; i < 101; i++) {
            muitas.add(op(m, "CANCELAR_DESPESA", "DESPESA", UUID.randomUUID().toString(), Map.of("motivo", "x")));
        }
        api.postCom(m.tokenAcesso(), "/api/sync/push", Map.of("operacoes", muitas))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.codigo").value("LOTE_GRANDE"));

        var editar = op(m, "EDITAR_VIAGEM", "VIAGEM", UUID.randomUUID().toString(), Map.of());
        JsonNode r = push(m, editar);
        assertThat(r.get(0).get("codigo").asString()).isEqualTo("TIPO_NAO_SUPORTADO");
    }

    // ---------------------------------------------------------------- pull

    /**
     * Cenário G (contrato no pull): a primeira carga traz só o que é do motorista, no formato do motorista; nada
     * de frete nem de viagem de outro motorista. As despesas do gestor na viagem dele vêm (Fase 10, D-051).
     */
    @Test
    void primeiraCargaTrazSoOQueEDoMotorista() throws Exception {
        var m = c.motorista("Pull G");
        var outro = c.motorista("Outro G");
        String minha = c.viagem(m, "9000.00").get("viagem").get("id").asString();
        String dele = c.viagem(outro, "9000.00").get("viagem").get("id").asString();
        c.iniciar(m, minha, 100_000);
        var diesel = despesa(m, minha, "COMBUSTIVEL", "400.00", "90");
        push(m, diesel);
        JsonNode administrativa = api.ler(api.postCom(c.gestor(), "/api/gestor/viagens/" + minha + "/despesas",
            despesaGestor("Taxa de balança")).andExpect(status().isCreated()));

        JsonNode pagina = pull(m, null);
        assertThat(pagina.get("temMais").asBoolean()).isFalse();
        Map<String, JsonNode> itens = porChave(pagina);
        assertThat(itens).containsKey("VIAGEM:" + minha).doesNotContainKey("VIAGEM:" + dele);
        assertThat(itens).containsKey("DESPESA:" + diesel.get("entidadeId"));
        JsonNode doGestor = itens.get("DESPESA:" + administrativa.get("despesa").get("id").asString());
        assertThat(doGestor).as("despesa do gestor na viagem dele").isNotNull();
        assertThat(doGestor.get("dados").get("lancadaPorVoce").asBoolean()).isFalse();
        assertThat(itens.get("DESPESA:" + diesel.get("entidadeId")).get("dados").get("lancadaPorVoce").asBoolean()).isTrue();
        assertThat(itens).containsKey("USUARIO:" + m.usuarioId());
        assertThat(itens.keySet()).anyMatch(k -> k.startsWith("HISTORICO_VIAGEM:"));

        JsonNode viagem = itens.get("VIAGEM:" + minha).get("dados");
        // Mesmas chaves da API online do motorista (o teste de contrato da Fase 4).
        assertThat(ViagensIntegracaoTest.chaves(viagem)).isEqualTo(new java.util.TreeSet<>(
            ViagensIntegracaoTest.CHAVES_MOTORISTA));
        JsonNode online = api.ler(api.getCom(m.tokenAcesso(), "/api/motorista/viagens/" + minha));
        assertThat(viagem).isEqualTo(online);
        JsonNode despesaOnline = api.ler(api.getCom(m.tokenAcesso(), "/api/motorista/viagens/" + minha + "/despesas"))
            .get(0);
        assertThat(itens.get("DESPESA:" + diesel.get("entidadeId")).get("dados")).isEqualTo(despesaOnline);
        for (JsonNode item : pagina.get("alteracoes")) {
            if (!item.get("entidade").asString().equals("DESPESA")) {
                ViagensIntegracaoTest.assertSemChavesProibidas(item);
            }
        }
        // O frete nunca; a despesa do gestor ("Taxa de balança") vem desde a Fase 10 (D-051).
        assertThat(pagina.toString()).doesNotContain("9000.00").contains("Taxa de balança");
    }

    /**
     * Incremental: depois da carga, só o que mudou. Viagem passada para outro motorista chega como REMOVIDA
     * ("saiu da sua visão"), e ele passa a recebê-la.
     */
    @Test
    void incrementalTrazMudancasERemocaoDeVisao() throws Exception {
        var m = c.motorista("Pull Inc");
        var outro = c.motorista("Outro Inc");
        JsonNode criada = c.viagem(m, "7000.00").get("viagem");
        String viagem = criada.get("id").asString();

        String cursor = carregarTudo(m);
        String cursorDoOutro = carregarTudo(outro);
        assertThat(pull(m, cursor).get("alteracoes")).isEmpty();

        api.patchCom(c.gestor(), "/api/gestor/viagens/" + viagem, Map.of("versao", criada.get("versao").asLong(),
                "motoristaId", outro.usuarioId().toString(), "justificativa", "Troca de escala"))
            .andExpect(status().isOk());

        JsonNode meu = pull(m, cursor);
        Map<String, JsonNode> itens = porChave(meu);
        assertThat(itens.get("VIAGEM:" + viagem).get("tipo").asString()).isEqualTo("REMOVIDA");
        assertThat(itens.get("VIAGEM:" + viagem).has("dados")).isFalse();
        JsonNode dele = pull(outro, cursorDoOutro);
        assertThat(porChave(dele).get("VIAGEM:" + viagem).get("tipo").asString()).isEqualTo("ATUALIZADA");
        // O cursor novo não devolve de novo o que já veio.
        assertThat(pull(m, meu.get("cursor").asString()).get("alteracoes")).isEmpty();
    }

    /**
     * O KM de referência (último KM conhecido do caminhão, mostrado em cinza no campo de saída) acompanha o
     * caminhão: quando uma viagem dele termina, a próxima viagem planejada volta ao aparelho com o KM novo.
     */
    @Test
    void proximaViagemDoCaminhaoChegaComOKmNovoDeReferencia() throws Exception {
        var m = c.motorista("Pull KM");
        var outro = c.motorista("Outro KM");
        String caminhao = c.caminhao(100_000).get("id").asString();
        String atual = api.ler(api.postCom(c.gestor(), "/api/gestor/viagens",
            Cenario.dadosViagem(outro.usuarioId(), caminhao, "5000.00")).andExpect(status().isCreated()))
            .get("viagem").get("id").asString();
        String proxima = api.ler(api.postCom(c.gestor(), "/api/gestor/viagens",
            Cenario.dadosViagem(m.usuarioId(), caminhao, "5000.00")).andExpect(status().isCreated()))
            .get("viagem").get("id").asString();
        String cursor = carregarTudo(m);
        assertThat(api.ler(api.getCom(m.tokenAcesso(), "/api/motorista/viagens/" + proxima))
            .get("caminhao").get("ultimaKm").asInt()).isEqualTo(100_000);

        c.iniciar(outro, atual, 100_000);
        c.finalizar(outro, atual, 101_234);

        JsonNode item = porChave(pull(m, cursor)).get("VIAGEM:" + proxima);
        assertThat(item).as("a viagem planejada precisa voltar no pull").isNotNull();
        assertThat(item.get("dados").get("caminhao").get("ultimaKm").asInt()).isEqualTo(101_234);
        ViagensIntegracaoTest.assertSemChavesProibidas(item);
    }

    @Test
    void cursorInvalidoOuDeOutraEpocaRespondeGone() throws Exception {
        var m = c.motorista("Pull 410");
        String cursor = carregarTudo(m);

        api.getCom(m.tokenAcesso(), "/api/sync/pull?cursor=lixo").andExpect(status().isGone())
            .andExpect(jsonPath("$.codigo").value("CURSOR_INVALIDO"));
        String deOutraEpoca = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(
            ("v1|" + UUID.randomUUID() + "|S|1").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        api.getCom(m.tokenAcesso(), "/api/sync/pull?cursor=" + deOutraEpoca).andExpect(status().isGone())
            .andExpect(jsonPath("$.codigo").value("EPOCA_ALTERADA"));
        // Posição "no futuro" (ex.: banco restaurado sem trocar a época): também não serve.
        String daqui = new String(java.util.Base64.getUrlDecoder().decode(cursor),
            java.nio.charset.StandardCharsets.UTF_8);
        String futuro = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(
            daqui.replaceAll("\\|S\\|\\d+$", "|S|999999999").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        api.getCom(m.tokenAcesso(), "/api/sync/pull?cursor=" + futuro).andExpect(status().isGone());

        // Desde a Fase 6 o gestor também sincroniza (ConflitosIntegracaoTest / GestorOfflineIntegracaoTest).
        api.getCom(c.gestor(), "/api/sync/pull").andExpect(status().isOk());
    }

    // ---------------------------------------------------------------- apoio

    // ---------------------------------------------------------------- Fase 10, etapa 10.1

    /** A observação de quem finaliza viaja offline e fica separada das observações do gestor. */
    @Test
    void observacaoDaFinalizacaoChegaPelaFila() throws Exception {
        var m = c.motorista("Offline Observação");
        String viagem = c.viagem(m, "6000.00").get("viagem").get("id").asString();
        var iniciar = op(m, "INICIAR_VIAGEM", "VIAGEM", viagem, Map.of("kmInicial", 100_000,
            "dataSaida", Cenario.hoje().toString()));
        var finalizar = op(m, "FINALIZAR_VIAGEM", "VIAGEM", viagem, Map.of("kmFinal", 100_700,
            "dataChegada", Cenario.hoje().toString(), "observacao", "  Pneu traseiro furou na volta.  "), iniciar);
        JsonNode r = push(m, iniciar, finalizar);
        assertThat(r.get(1).get("situacao").asString()).isEqualTo("ACEITA");

        // A mesma finalização repetida (D-027) com outro texto: aceita sem efeito; vale a primeira observação.
        var repetida = op(m, "FINALIZAR_VIAGEM", "VIAGEM", viagem, Map.of("kmFinal", 100_700,
            "dataChegada", Cenario.hoje().toString(), "observacao", "Outro texto"));
        assertThat(push(m, repetida).get(0).get("situacao").asString()).isEqualTo("ACEITA");

        JsonNode doMotorista = api.ler(api.getCom(m.tokenAcesso(), "/api/motorista/viagens/" + viagem));
        assertThat(doMotorista.get("observacoesFinalizacao").asString()).isEqualTo("Pneu traseiro furou na volta.");
        JsonNode doGestor = api.ler(api.getCom(c.gestor(), "/api/gestor/viagens/" + viagem));
        assertThat(doGestor.get("observacoesFinalizacao").asString()).isEqualTo("Pneu traseiro furou na volta.");
        assertThat(doGestor.get("observacoes").isNull()).as("o campo do gestor não é tocado").isTrue();
        JsonNode historico = api.ler(api.getCom(c.gestor(), "/api/gestor/viagens/" + viagem + "/historico"));
        assertThat(historico.toString()).contains("Pneu traseiro furou na volta.");
    }

    /** Sem observação (aparelho com a versão antiga do aplicativo): continua funcionando, com o campo vazio. */
    @Test
    void finalizacaoSemObservacaoContinuaValendo() throws Exception {
        var m = c.motorista("Offline Sem Observação");
        String viagem = c.viagem(m, "6000.00").get("viagem").get("id").asString();
        c.iniciar(m, viagem, 100_000);
        var finalizar = op(m, "FINALIZAR_VIAGEM", "VIAGEM", viagem, Map.of("kmFinal", 100_500,
            "dataChegada", Cenario.hoje().toString()));
        assertThat(push(m, finalizar).get(0).get("situacao").asString()).isEqualTo("ACEITA");
        JsonNode ficha = api.ler(api.getCom(m.tokenAcesso(), "/api/motorista/viagens/" + viagem));
        assertThat(ficha.get("observacoesFinalizacao").isNull()).isTrue();
    }

    Map<String, Object> op(ClienteApi.Sessao m, String tipo, String entidade, String entidadeId,
                           Map<String, Object> dados, Map<?, ?>... dependeDe) {
        Map<String, Object> op = new LinkedHashMap<>();
        op.put("id", UUID.randomUUID().toString());
        op.put("usuarioId", m.usuarioId().toString());
        op.put("dispositivoId", m.identificadorAparelho().toString());
        op.put("tipo", tipo);
        op.put("entidade", entidade);
        op.put("entidadeId", entidadeId);
        op.put("dependeDe", java.util.Arrays.stream(dependeDe).map(d -> d.get("id").toString()).toList());
        op.put("criadoEmDispositivo", OffsetDateTime.now().toString());
        op.put("versaoFormato", 1);
        op.put("dados", dados);
        return op;
    }

    Map<String, Object> despesa(ClienteApi.Sessao m, String viagem, String categoria, String valor, String litros,
                                Map<?, ?>... dependeDe) {
        Map<String, Object> d = new HashMap<>();
        d.put("viagemId", viagem);
        d.put("categoria", categoria);
        d.put("valor", valor);
        d.put("litros", litros);
        d.put("data", Cenario.hoje().toString());
        d.put("descricao", null);
        return op(m, "REGISTRAR_DESPESA", "DESPESA", UUID.randomUUID().toString(), d, dependeDe);
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> dados(Map<String, Object> op) {
        return (Map<String, Object>) op.get("dados");
    }

    @SafeVarargs
    final JsonNode push(ClienteApi.Sessao m, Map<String, Object>... ops) throws Exception {
        return api.ler(api.postCom(m.tokenAcesso(), "/api/sync/push", Map.of("operacoes", List.of(ops)))
            .andExpect(status().isOk())).get("resultados");
    }

    JsonNode pull(ClienteApi.Sessao m, String cursor) throws Exception {
        return api.ler(api.getCom(m.tokenAcesso(), "/api/sync/pull" + (cursor == null ? "" : "?cursor=" + cursor))
            .andExpect(status().isOk()));
    }

    String carregarTudo(ClienteApi.Sessao m) throws Exception {
        JsonNode p = pull(m, null);
        while (p.get("temMais").asBoolean()) {
            p = pull(m, p.get("cursor").asString());
        }
        return p.get("cursor").asString();
    }

    static Map<String, JsonNode> porChave(JsonNode pagina) {
        Map<String, JsonNode> r = new LinkedHashMap<>();
        pagina.get("alteracoes").forEach(a -> r.put(a.get("entidade").asString() + ":" + a.get("id").asString(), a));
        return r;
    }

    static List<String> ids(JsonNode lista) {
        List<String> r = new ArrayList<>();
        lista.forEach(n -> r.add(n.get("id").asString()));
        return r;
    }

    Map<String, Object> despesaGestor(String descricao) {
        Map<String, Object> d = new HashMap<>();
        d.put("categoria", "OUTROS");
        d.put("valor", "35.00");
        d.put("data", Cenario.hoje().toString());
        d.put("descricao", descricao);
        d.put("justificativa", "Lançada pelo escritório");
        return d;
    }

    void corrigirComoGestor(String despesa, String valor, String descricao) throws Exception {
        long versao = jdbc.sql("SELECT versao FROM despesas WHERE id = :id").param("id", UUID.fromString(despesa))
            .query(Long.class).single();
        Map<String, Object> corpo = new HashMap<>();
        corpo.put("versao", versao);
        corpo.put("categoria", "COMBUSTIVEL");
        corpo.put("valor", valor);
        corpo.put("litros", "70");
        corpo.put("data", Cenario.hoje().toString());
        corpo.put("descricao", descricao);
        corpo.put("justificativa", "Conferido com a nota");
        api.patchCom(c.gestor(), "/api/gestor/despesas/" + despesa, corpo).andExpect(status().isOk());
    }

    JsonNode despesaAtual(ClienteApi.Sessao m, String viagem, String despesa) throws Exception {
        for (JsonNode d : api.ler(api.getCom(m.tokenAcesso(), "/api/motorista/viagens/" + viagem + "/despesas"))) {
            if (d.get("id").asString().equals(despesa)) {
                return d;
            }
        }
        throw new AssertionError("despesa não encontrada: " + despesa);
    }

    long contar(String deOnde) {
        return jdbc.sql("SELECT count(*) FROM " + deOnde).query(Long.class).single();
    }
}
