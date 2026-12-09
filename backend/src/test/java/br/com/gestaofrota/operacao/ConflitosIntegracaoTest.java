package br.com.gestaofrota.operacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.gestaofrota.PostgresTeste;
import br.com.gestaofrota.RelogioDeTeste;
import br.com.gestaofrota.usuarios.ClienteApi;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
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
 * Fase 6, etapa 1: conflitos e Pendências da frota (SINCRONIZACAO.md §6 e §7), com os testes que o prompt master
 * pede: dois gestores editando a mesma viagem, frete alterado offline enquanto o motorista finaliza, conflito
 * financeiro e cancelamento com operações pendentes. PostgreSQL real, API real.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresTeste.class, RelogioDeTeste.Config.class})
@TestPropertySource(properties = "teste.banco=operacao")
class ConflitosIntegracaoTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    Cenario c;
    ClienteApi api;

    @BeforeEach
    void preparar() {
        c = new Cenario(mvc, jdbc);
        api = c.api;
    }

    /** Cenário D: dois aparelhos do gestor mudam o frete a partir da mesma base. O segundo vira conflito. */
    @Test
    void doisGestoresEditandoAMesmaViagem() throws Exception {
        var m = c.motorista("Conflito D");
        String viagem = c.viagem(m, "10000.00").get("viagem").get("id").asString();
        var celular = c.gestorNoAparelho();
        var escritorio = c.gestorNoAparelho();

        var primeiro = alterar(celular, viagem, Map.of(
            "valorFrete", campo("10000.00", "11000.00"),
            "cliente", campo("Cooperativa Agrícola", "Coop. Rio Verde")));
        var segundo = alterar(escritorio, viagem, Map.of(
            "valorFrete", campo("10000.00", "12000.00"),
            "carga", campo("Soja a granel", "Milho")));
        assertThat(push(celular, primeiro).get(0).get("situacao").asString()).isEqualTo("ACEITA");
        JsonNode r = push(escritorio, segundo).get(0);

        // O campo sem disputa (carga) é aplicado; o frete espera a decisão.
        assertThat(r.get("situacao").asString()).isEqualTo("CONFLITO");
        assertThat(r.get("aplicados")).hasSize(1);
        assertThat(r.get("aplicados").get(0).asString()).isEqualTo("carga");
        assertThat(r.get("conflitos")).hasSize(1);
        JsonNode ficha = ficha(viagem);
        assertThat(ficha.get("valorFrete").asString()).isEqualTo("11000.00");
        assertThat(ficha.get("cliente").asString()).isEqualTo("Coop. Rio Verde");
        assertThat(ficha.get("carga").asString()).isEqualTo("Milho");

        String id = r.get("conflitos").get(0).asString();
        JsonNode conflito = conflito(id);
        assertThat(conflito.get("campo").asString()).isEqualTo("valorFrete");
        assertThat(conflito.get("base").asString()).isEqualTo("10000.00");
        assertThat(conflito.get("servidor").asString()).isEqualTo("11000.00");
        assertThat(conflito.get("atual").asString()).isEqualTo("11000.00");
        assertThat(conflito.get("proposto").asString()).isEqualTo("12000.00");
        assertThat(conflito.get("propostoPor").asString()).isEqualTo("Gestora Operação");
        assertThat(conflito.get("servidorAlteradoPor").asString()).isEqualTo("Gestora Operação");
        assertThat(conflito.get("viagem").asString()).isEqualTo("Rio Verde/GO → Santos/SP");

        String url = "/api/gestor/conflitos/" + id + "/resolver";
        api.postCom(c.gestor(), url, Map.of("resolucao", "APLICAR_PROPOSTO", "atualVisto", "11000.00"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.codigo").value("JUSTIFICATIVA_OBRIGATORIA"));
        // Decidir em cima de um valor velho (a tela mostrava outro) é recusado: recarregar e decidir de novo.
        api.postCom(c.gestor(), url, resolucao("APLICAR_PROPOSTO", null, "10500.00"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.codigo").value("VALOR_MUDOU"));
        api.postCom(m.tokenAcesso(), url, resolucao("APLICAR_PROPOSTO", null, "11000.00"))
            .andExpect(status().isForbidden());

        api.postCom(c.gestor(), url, resolucao("APLICAR_PROPOSTO", null, "11000"))
            .andExpect(status().is2xxSuccessful());
        assertThat(ficha(viagem).get("valorFrete").asString()).isEqualTo("12000.00");
        assertThat(abertos().stream().noneMatch(x -> x.get("id").asString().equals(id))).isTrue();
        assertThat(contar("conflitos WHERE id = '" + id + "' AND situacao = 'RESOLVIDO' AND resolucao = "
            + "'APLICAR_PROPOSTO' AND valor_final #>> '{}' = '12000.00'")).isEqualTo(1);
        assertThat(contar("auditoria WHERE entidade = 'CONFLITO' AND entidade_id = '" + id + "' AND operacao = 'RESOLUCAO'"))
            .isEqualTo(1);
        api.postCom(c.gestor(), url, resolucao("MANTER_SERVIDOR", null, null))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.codigo").value("CONFLITO_JA_RESOLVIDO"));
        // O motorista não vê conflitos nem a contagem.
        api.getCom(m.tokenAcesso(), "/api/gestor/conflitos").andExpect(status().isForbidden());
    }

    /**
     * Cenário C: o gestor muda o frete offline e o motorista finaliza offline. Campos diferentes: os dois valem,
     * em qualquer ordem de chegada, sem conflito.
     */
    @Test
    void freteOfflineDoGestorEFinalizacaoOfflineDoMotoristaSeCombinam() throws Exception {
        for (boolean motoristaPrimeiro : List.of(true, false)) {
            var m = c.motorista("Cenário C " + motoristaPrimeiro);
            String viagem = c.viagem(m, "10000.00").get("viagem").get("id").asString();
            c.iniciar(m, viagem, 100_000);
            var g = c.gestorNoAparelho();
            var frete = alterar(g, viagem, Map.of("valorFrete", campo("10000.00", "11000.00")));
            var fim = op(m, "FINALIZAR_VIAGEM", "VIAGEM", viagem, Map.of("kmFinal", 100_900,
                "dataChegada", Cenario.hoje().toString()));
            JsonNode a = motoristaPrimeiro ? push(m, fim) : push(g, frete);
            JsonNode b = motoristaPrimeiro ? push(g, frete) : push(m, fim);
            assertThat(a.get(0).get("situacao").asString()).isEqualTo("ACEITA");
            assertThat(b.get(0).get("situacao").asString()).isEqualTo("ACEITA");
            JsonNode f = ficha(viagem);
            assertThat(f.get("status").asString()).isEqualTo("CONCLUIDA");
            assertThat(f.get("kmFinal").asInt()).isEqualTo(100_900);
            assertThat(f.get("valorFrete").asString()).isEqualTo("11000.00");
            assertThat(contar("conflitos WHERE viagem_id = '" + viagem + "'")).isZero();
        }
    }

    /** Regra violada não é conflito: frete abaixo do já recebido (R5) é RECUSADO, mesmo vindo offline. */
    @Test
    void freteOfflineAbaixoDoRecebidoERecusadoENaoViraConflito() throws Exception {
        var m = c.motorista("Conflito R5");
        String viagem = c.viagem(m, "10000.00").get("viagem").get("id").asString();
        api.postCom(c.gestor(), "/api/gestor/viagens/" + viagem + "/recebimentos",
            Map.of("valor", "6000.00", "data", Cenario.hoje().toString(), "forma", "PIX")).andExpect(status().isCreated());
        var g = c.gestorNoAparelho();

        JsonNode r = push(g, alterar(g, viagem, Map.of("valorFrete", campo("10000.00", "5000.00")))).get(0);
        assertThat(r.get("situacao").asString()).isEqualTo("REJEITADA");
        assertThat(r.get("codigo").asString()).isEqualTo("FRETE_ABAIXO_DO_RECEBIDO");
        assertThat(ficha(viagem).get("valorFrete").asString()).isEqualTo("10000.00");
        assertThat(contar("conflitos WHERE viagem_id = '" + viagem + "'")).isZero();

        // E o motorista não pode alterar viagem, nem com a operação montada à mão.
        JsonNode doMotorista = push(m, op(m, "ALTERAR_VIAGEM", "VIAGEM", viagem, Map.of("campos",
            Map.of("cliente", campo("Cooperativa Agrícola", "Outro"))))).get(0);
        assertThat(doMotorista.get("situacao").asString()).isEqualTo("REJEITADA");
        assertThat(doMotorista.get("codigo").asString()).isEqualTo("PERMISSAO_NEGADA");
    }

    /**
     * Regressão (CI da Fase 6): uma recusa apontando para viagem que não existe derrubava a lista inteira com 500.
     * A busca do trajeto lançava erro dentro da transação da listagem; capturar a exceção não bastava, porque o
     * Spring já tinha marcado a transação para ser desfeita.
     */
    @Test
    void pendenciaDeViagemInexistenteNaoDerrubaALista() throws Exception {
        var s = c.motorista("Viagem Fantasma");
        var despesa = op(s, "REGISTRAR_DESPESA", "DESPESA", UUID.randomUUID().toString(), Map.of(
            "viagemId", UUID.randomUUID().toString(), "categoria", "PEDAGIO", "valor", "10.00",
            "data", Cenario.hoje().toString()));
        assertThat(push(s, despesa).get(0).get("situacao").asString()).isEqualTo("REJEITADA");
        JsonNode p = pendenciaDa(despesa);
        assertThat(p.get("viagem").isNull()).isTrue();
    }

    /**
     * Cancelamento com operações pendentes: o motorista, offline, lançou uma despesa e finalizou uma viagem que o
     * gestor cancelou. As duas são recusadas e aparecem nas Pendências da frota; a despesa vira administrativa
     * (DS8), a finalização é arquivada com justificativa. Nada some sem rastro.
     */
    @Test
    void cancelamentoComOperacoesPendentesVaiParaAsPendenciasDaFrota() throws Exception {
        var m = c.motorista("Pendência Frota");
        String viagem = c.viagem(m, "8000.00").get("viagem").get("id").asString();
        c.iniciar(m, viagem, 100_000);
        api.postCom(c.gestor(), "/api/gestor/viagens/" + viagem + "/cancelar", Map.of("motivo", "Cliente desistiu"))
            .andExpect(status().isOk());

        Map<String, Object> d = new HashMap<>();
        d.put("viagemId", viagem);
        d.put("categoria", "PEDAGIO");
        d.put("valor", "87.30");
        d.put("litros", null);
        d.put("data", Cenario.hoje().toString());
        d.put("descricao", "Praça de Itirapina");
        var pedagio = op(m, "REGISTRAR_DESPESA", "DESPESA", UUID.randomUUID().toString(), d);
        var fim = op(m, "FINALIZAR_VIAGEM", "VIAGEM", viagem, Map.of("kmFinal", 100_500,
            "dataChegada", Cenario.hoje().toString()));
        JsonNode r = push(m, pedagio, fim);
        assertThat(r.get(0).get("codigo").asString()).isEqualTo("VIAGEM_CANCELADA");
        assertThat(r.get(1).get("codigo").asString()).isEqualTo("VIAGEM_CANCELADA");

        JsonNode pDespesa = pendenciaDa(pedagio);
        JsonNode pFim = pendenciaDa(fim);
        assertThat(pDespesa.get("motorista").asString()).isEqualTo("Pendência Frota");
        assertThat(pDespesa.get("viagem").asString()).isEqualTo("Rio Verde/GO → Santos/SP");
        assertThat(pDespesa.get("podeLancar").asBoolean()).isTrue();
        assertThat(pDespesa.get("dados").get("valor").asString()).isEqualTo("87.30");
        assertThat(pFim.get("podeLancar").asBoolean()).isFalse();
        assertThat(api.ler(api.getCom(c.gestor(), "/api/gestor/atencao")).get("pendencias").asLong()).isPositive();
        api.getCom(m.tokenAcesso(), "/api/gestor/pendencias-da-frota").andExpect(status().isForbidden());

        String base = "/api/gestor/pendencias-da-frota/";
        api.postCom(c.gestor(), base + pDespesa.get("id").asString() + "/lancar-como-administrativa",
            Map.of("justificativa", "x")).andExpect(status().isBadRequest());
        JsonNode lancada = api.ler(api.postCom(c.gestor(), base + pDespesa.get("id").asString()
            + "/lancar-como-administrativa", Map.of("justificativa", "Pedágio pago de verdade, nota no escritório"))
            .andExpect(status().isOk()));
        // Mesmo identificador da despesa do aparelho: um reenvio do motorista não duplicaria.
        assertThat(lancada.get("despesaId").asString()).isEqualTo(pedagio.get("entidadeId").toString());
        JsonNode despesas = api.ler(api.getCom(c.gestor(), "/api/gestor/viagens/" + viagem + "/despesas"));
        assertThat(despesas).hasSize(1);
        assertThat(despesas.get(0).get("valor").asString()).isEqualTo("87.30");

        api.postCom(c.gestor(), base + pFim.get("id").asString() + "/lancar-como-administrativa",
            Map.of("justificativa", "Tentando lançar finalização")).andExpect(status().isUnprocessableContent())
            .andExpect(jsonPath("$.codigo").value("NAO_E_DESPESA"));
        api.postCom(c.gestor(), base + pFim.get("id").asString() + "/arquivar",
            Map.of("justificativa", "Viagem cancelada; o KM não importa")).andExpect(status().isOk());
        api.postCom(c.gestor(), base + pFim.get("id").asString() + "/arquivar",
            Map.of("justificativa", "De novo, por engano")).andExpect(status().isConflict())
            .andExpect(jsonPath("$.codigo").value("PENDENCIA_JA_TRATADA"));

        JsonNode lista = api.ler(api.getCom(c.gestor(), "/api/gestor/pendencias-da-frota"));
        lista.forEach(p -> assertThat(p.get("entidadeId").asString())
            .isNotIn(pedagio.get("entidadeId").toString(), viagem));
        assertThat(contar("operacoes_processadas WHERE operacao_id IN ('" + pedagio.get("id") + "', '" + fim.get("id")
            + "') AND tratada_em IS NOT NULL")).isEqualTo(2);
        assertThat(contar("auditoria WHERE entidade = 'PENDENCIA' AND operacao IN ('ARQUIVAMENTO', "
            + "'LANCAMENTO_ADMINISTRATIVO')")).isGreaterThanOrEqualTo(2);

        // O reenvio da mesma operação continua devolvendo a mesma resposta guardada (a recusa original).
        JsonNode repetida = push(m, pedagio).get(0);
        assertThat(repetida.get("repetida").asBoolean()).isTrue();
        assertThat(repetida.get("codigo").asString()).isEqualTo("VIAGEM_CANCELADA");
    }

    /** Motorista finaliza offline com outro KM: conflito no KM; o gestor digita o valor certo (conferido no painel). */
    @Test
    void kmDeChegadaDivergenteEResolvidoComValorDigitado() throws Exception {
        var m = c.motorista("Conflito KM");
        String viagem = c.viagem(m, "5000.00").get("viagem").get("id").asString();
        c.iniciar(m, viagem, 100_000);
        api.postCom(c.gestor(), "/api/gestor/viagens/" + viagem + "/finalizar", Map.of("km", 100_800,
            "data", Cenario.hoje().toString(), "justificativa", "Motorista avisou por telefone"))
            .andExpect(status().isOk());

        JsonNode r = push(m, op(m, "FINALIZAR_VIAGEM", "VIAGEM", viagem, Map.of("kmFinal", 100_750,
            "dataChegada", Cenario.hoje().toString()))).get(0);
        assertThat(r.get("situacao").asString()).isEqualTo("CONFLITO");
        String id = r.get("conflitos").get(0).asString();
        JsonNode cf = conflito(id);
        assertThat(cf.get("campo").asString()).isEqualTo("kmFinal");
        assertThat(cf.get("base").isNull()).as("na transição, a base é vazia").isTrue();
        assertThat(cf.get("propostoPor").asString()).isEqualTo("Conflito KM");

        api.postCom(c.gestor(), "/api/gestor/conflitos/" + id + "/resolver",
            resolucao("VALOR_MANUAL", "100760", "100800")).andExpect(status().is2xxSuccessful());
        assertThat(ficha(viagem).get("kmFinal").asInt()).isEqualTo(100_760);
        JsonNode doMotorista = api.ler(api.getCom(m.tokenAcesso(), "/api/motorista/viagens/" + viagem));
        assertThat(doMotorista.get("kmFinal").asInt()).isEqualTo(100_760);
    }

    /** Correção de despesa do motorista que bate com a do gestor no mesmo campo: o gestor decide manter a dele. */
    @Test
    void correcaoDeDespesaEmConflitoMantidaPeloGestor() throws Exception {
        var m = c.motorista("Conflito Despesa");
        String viagem = c.viagem(m, "5000.00").get("viagem").get("id").asString();
        c.iniciar(m, viagem, 100_000);
        Map<String, Object> d = new HashMap<>();
        d.put("viagemId", viagem);
        d.put("categoria", "COMBUSTIVEL");
        d.put("valor", "300.00");
        d.put("litros", "70");
        d.put("data", Cenario.hoje().toString());
        d.put("descricao", null);
        var diesel = op(m, "REGISTRAR_DESPESA", "DESPESA", UUID.randomUUID().toString(), d);
        push(m, diesel);
        String despesa = diesel.get("entidadeId").toString();
        JsonNode atual = api.ler(api.getCom(c.gestor(), "/api/gestor/viagens/" + viagem + "/despesas")).get(0);
        api.patchCom(c.gestor(), "/api/gestor/despesas/" + despesa, Map.of("versao", atual.get("versao").asLong(),
            "categoria", "COMBUSTIVEL", "valor", "350.00", "litros", "70", "data", Cenario.hoje().toString()))
            .andExpect(status().isOk());

        JsonNode r = push(m, op(m, "CORRIGIR_DESPESA", "DESPESA", despesa, Map.of("campos", Map.of(
            "valor", campo("300.00", "330.00"), "descricao", campo(null, "Posto Graal"))))).get(0);
        assertThat(r.get("situacao").asString()).isEqualTo("CONFLITO");
        assertThat(r.get("aplicados").get(0).asString()).isEqualTo("descricao");
        JsonNode cf = conflito(r.get("conflitos").get(0).asString());
        assertThat(cf.get("entidade").asString()).isEqualTo("DESPESA");
        assertThat(cf.get("contexto").asString()).isEqualTo("Despesa: COMBUSTIVEL");
        assertThat(cf.get("atual").asString()).isEqualTo("350.00");

        api.postCom(c.gestor(), "/api/gestor/conflitos/" + cf.get("id").asString() + "/resolver",
            resolucao("MANTER_SERVIDOR", null, "350.00")).andExpect(status().is2xxSuccessful());
        JsonNode depois = api.ler(api.getCom(c.gestor(), "/api/gestor/viagens/" + viagem + "/despesas")).get(0);
        assertThat(depois.get("valor").asString()).isEqualTo("350.00");
        assertThat(depois.get("descricao").asString()).isEqualTo("Posto Graal");
    }

    /** O banco protege o histórico: conflito resolvido não muda mais, e nada se apaga. */
    @Test
    void historicoDeConflitosEOperacoesEImutavel() throws Exception {
        var m = c.motorista("Imutável");
        String viagem = c.viagem(m, "5000.00").get("viagem").get("id").asString();
        var g1 = c.gestorNoAparelho();
        var g2 = c.gestorNoAparelho();
        push(g1, alterar(g1, viagem, Map.of("observacoes", campo(null, "Carga frágil"))));
        String id = push(g2, alterar(g2, viagem, Map.of("observacoes", campo(null, "Descarga até 18h"))))
            .get(0).get("conflitos").get(0).asString();

        assertThatThrownBy(() -> jdbc.sql("UPDATE conflitos SET valor_proposto = to_jsonb('x'::text) WHERE id = :id")
            .param("id", UUID.fromString(id)).update()).hasMessageContaining("conflitos");
        assertThatThrownBy(() -> jdbc.sql("DELETE FROM conflitos WHERE id = :id").param("id", UUID.fromString(id))
            .update()).hasMessageContaining("imutáveis");
        api.postCom(c.gestor(), "/api/gestor/conflitos/" + id + "/resolver",
            resolucao("VALOR_MANUAL", "Carga frágil; descarga até 18h", "Carga frágil"))
            .andExpect(status().is2xxSuccessful());
        assertThat(ficha(viagem).get("observacoes").asString()).isEqualTo("Carga frágil; descarga até 18h");
        assertThatThrownBy(() -> jdbc.sql("UPDATE conflitos SET justificativa = 'outra' WHERE id = :id")
            .param("id", UUID.fromString(id)).update()).hasMessageContaining("conflitos");

        assertThatThrownBy(() -> jdbc.sql("UPDATE operacoes_processadas SET mensagem_erro = 'x' WHERE usuario_id = :u")
            .param("u", g1.usuarioId()).update()).hasMessageContaining("operacoes_processadas");
        assertThatThrownBy(() -> jdbc.sql("DELETE FROM operacoes_processadas WHERE usuario_id = :u")
            .param("u", g1.usuarioId()).update()).hasMessageContaining("imutáveis");
    }

    // ---------------------------------------------------------------- apoio

    static Map<String, Object> campo(String base, String novo) {
        Map<String, Object> m = new HashMap<>();
        m.put("base", base);
        m.put("novo", novo);
        return m;
    }

    static Map<String, Object> resolucao(String resolucao, String valor, String atualVisto) {
        Map<String, Object> m = new HashMap<>();
        m.put("resolucao", resolucao);
        m.put("valor", valor);
        m.put("atualVisto", atualVisto);
        m.put("justificativa", "Conferido com o motorista por telefone");
        return m;
    }

    Map<String, Object> alterar(ClienteApi.Sessao g, String viagem, Map<String, Object> campos) {
        return op(g, "ALTERAR_VIAGEM", "VIAGEM", viagem, Map.of("campos", campos));
    }

    Map<String, Object> op(ClienteApi.Sessao s, String tipo, String entidade, String entidadeId,
                           Map<String, Object> dados) {
        Map<String, Object> op = new LinkedHashMap<>();
        op.put("id", UUID.randomUUID().toString());
        op.put("usuarioId", s.usuarioId().toString());
        op.put("dispositivoId", s.identificadorAparelho().toString());
        op.put("tipo", tipo);
        op.put("entidade", entidade);
        op.put("entidadeId", entidadeId);
        op.put("dependeDe", List.of());
        op.put("criadoEmDispositivo", OffsetDateTime.now().toString());
        op.put("versaoFormato", 1);
        op.put("dados", dados);
        return op;
    }

    @SafeVarargs
    final JsonNode push(ClienteApi.Sessao s, Map<String, Object>... ops) throws Exception {
        return api.ler(api.postCom(s.tokenAcesso(), "/api/sync/push", Map.of("operacoes", List.of(ops)))
            .andExpect(status().isOk())).get("resultados");
    }

    JsonNode ficha(String viagem) throws Exception {
        return api.ler(api.getCom(c.gestor(), "/api/gestor/viagens/" + viagem).andExpect(status().isOk()));
    }

    List<JsonNode> abertos() throws Exception {
        List<JsonNode> r = new java.util.ArrayList<>();
        api.ler(api.getCom(c.gestor(), "/api/gestor/conflitos").andExpect(status().isOk())).forEach(r::add);
        return r;
    }

    JsonNode conflito(String id) throws Exception {
        return abertos().stream().filter(x -> x.get("id").asString().equals(id)).findFirst().orElseThrow();
    }

    JsonNode pendenciaDa(Map<String, Object> op) throws Exception {
        String operacao = op.get("id").toString();
        UUID linha = jdbc.sql("SELECT id FROM operacoes_processadas WHERE operacao_id = :o")
            .param("o", UUID.fromString(operacao)).query(UUID.class).single();
        JsonNode lista = api.ler(api.getCom(c.gestor(), "/api/gestor/pendencias-da-frota").andExpect(status().isOk()));
        for (JsonNode p : lista) {
            if (p.get("id").asString().equals(linha.toString())) {
                return p;
            }
        }
        throw new AssertionError("pendência não listada: " + operacao);
    }

    long contar(String deOnde) {
        return jdbc.sql("SELECT count(*) FROM " + deOnde).query(Long.class).single();
    }
}
