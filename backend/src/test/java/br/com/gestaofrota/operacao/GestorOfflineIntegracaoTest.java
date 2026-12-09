package br.com.gestaofrota.operacao;

import static org.assertj.core.api.Assertions.assertThat;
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
 * Fase 6, etapa 2: o gestor offline. Pull com a frota inteira no MESMO formato das rotas online do gestor, e as
 * operações administrativas pelo push, passando pelos mesmos casos de uso (e regras) da tela.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresTeste.class, RelogioDeTeste.Config.class})
@TestPropertySource(properties = "teste.banco=operacao")
class GestorOfflineIntegracaoTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    Cenario c;
    ClienteApi api;

    @BeforeEach
    void preparar() {
        c = new Cenario(mvc, jdbc);
        api = c.api;
    }

    /**
     * Contrato: cada item do pull do gestor é IGUAL ao que a rota online devolve para a mesma entidade. Assim as
     * telas leem os mesmos campos com ou sem internet, e nenhum dado a mais (ou a menos) passa pelo pull.
     */
    @Test
    void pullDoGestorTrazAFrotaNoMesmoFormatoDasRotasOnline() throws Exception {
        var m = c.motorista("Pull Gestor");
        String viagem = c.viagem(m, "9000.00").get("viagem").get("id").asString();
        c.iniciar(m, viagem, 100_000);
        String despesa = api.ler(api.postCom(m.tokenAcesso(), "/api/motorista/viagens/" + viagem + "/despesas",
            Map.of("categoria", "PEDAGIO", "valor", "42.10", "data", Cenario.hoje().toString())))
            .get("despesa").get("id").asString();
        String recebimento = api.ler(api.postCom(c.gestor(), "/api/gestor/viagens/" + viagem + "/recebimentos",
            Map.of("valor", "3000.00", "data", Cenario.hoje().toString(), "forma", "PIX"))).get("id").asString();
        var g = c.gestorNoAparelho();

        Map<String, JsonNode> tudo = carregarTudo(g);

        JsonNode v = tudo.get("VIAGEM:" + viagem).get("dados");
        assertThat(v).isEqualTo(api.ler(api.getCom(c.gestor(), "/api/gestor/viagens/" + viagem)));
        assertThat(v.get("valorFrete").asString()).isEqualTo("9000.00");
        assertThat(tudo.get("DESPESA:" + despesa).get("dados"))
            .isEqualTo(item(api.ler(api.getCom(c.gestor(), "/api/gestor/viagens/" + viagem + "/despesas")), despesa));
        assertThat(tudo.get("RECEBIMENTO:" + recebimento).get("dados")).isEqualTo(item(api.ler(
            api.getCom(c.gestor(), "/api/gestor/viagens/" + viagem + "/recebimentos")), recebimento));
        String caminhao = v.get("caminhao").get("id").asString();
        assertThat(tudo.get("CAMINHAO:" + caminhao).get("dados"))
            .isEqualTo(item(api.ler(api.getCom(c.gestor(), "/api/gestor/caminhoes")), caminhao));
        assertThat(tudo.get("USUARIO:" + m.usuarioId()).get("dados"))
            .isEqualTo(item(api.ler(api.getCom(c.gestor(), "/api/gestor/usuarios")), m.usuarioId().toString()));
        JsonNode historicoOnline = api.ler(api.getCom(c.gestor(), "/api/gestor/viagens/" + viagem + "/historico"));
        for (JsonNode h : historicoOnline) {
            JsonNode doPull = tudo.get("HISTORICO_VIAGEM:" + h.get("id").asString()).get("dados");
            assertThat(doPull.get("viagemId").asString()).isEqualTo(viagem);
            assertThat(((tools.jackson.databind.node.ObjectNode) doPull.deepCopy()).without("viagemId")).isEqualTo(h);
        }
    }

    /** Incremental: o que motoristas e outros aparelhos fazem chega ao aparelho do gestor. */
    @Test
    void incrementalDoGestorRecebeOQueAFrotaFez() throws Exception {
        var m = c.motorista("Incremental Gestor");
        String viagem = c.viagem(m, "5000.00").get("viagem").get("id").asString();
        var g = c.gestorNoAparelho();
        String cursor = cursorFinal(g);

        // O motorista começa com um KM que diverge do caminhão: alerta aberto dentro da viagem do gestor.
        api.postCom(m.tokenAcesso(), "/api/motorista/viagens/" + viagem + "/iniciar",
            Map.of("kmInicial", 100_900, "dataSaida", Cenario.hoje().toString())).andExpect(status().isOk());
        JsonNode p = pull(g, cursor);
        JsonNode v = porChave(p).get("VIAGEM:" + viagem).get("dados");
        assertThat(v.get("status").asString()).isEqualTo("EM_ANDAMENTO");
        assertThat(v.get("alertas")).hasSize(1);
        String alerta = v.get("alertas").get(0).get("id").asString();

        // Aceitar o alerta pelo push (offline) faz a viagem voltar sem ele.
        JsonNode r = push(g, op(g, "ACEITAR_DIVERGENCIA_KM", "REGISTRO_KM", alerta,
            Map.of("justificativa", "Painel do caminhão trocado na oficina"))).get(0);
        assertThat(r.get("situacao").asString()).isEqualTo("ACEITA");
        JsonNode depois = porChave(pull(g, p.get("cursor").asString())).get("VIAGEM:" + viagem).get("dados");
        assertThat(depois.get("alertas")).isEmpty();
    }

    /** Um dia de escritório sem internet: tudo num lote, na ordem, com dependências. */
    @Test
    void gestorOfflineCadastraOperaERecebeNumLoteSo() throws Exception {
        var m = c.motorista("Gestor Offline");
        var g = c.gestorNoAparelho();
        String placa = Cenario.placaAleatoria();
        String caminhao = UUID.randomUUID().toString();
        String viagem = UUID.randomUUID().toString();
        String recebimento = UUID.randomUUID().toString();

        var novoCaminhao = op(g, "CRIAR_CAMINHAO", "CAMINHAO", caminhao, Map.of("placa", placa,
            "modelo", "Scania R450", "ano", "2021", "capacidadeKg", "25000.00", "kmAtual", 50_000));
        Map<String, Object> dv = new HashMap<>(Cenario.dadosViagem(m.usuarioId(), caminhao, "12000.00"));
        var novaViagem = op(g, "CRIAR_VIAGEM", "VIAGEM", viagem, dv, novoCaminhao);
        var receber = op(g, "REGISTRAR_RECEBIMENTO", "RECEBIMENTO", recebimento, Map.of("viagemId", viagem,
            "valor", "4000.00", "data", Cenario.hoje().toString(), "forma", "TRANSFERENCIA", "descricao", "Adiantamento"),
            novaViagem);
        var frete = op(g, "ALTERAR_VIAGEM", "VIAGEM", viagem, Map.of("campos",
            Map.of("valorFrete", Map.of("base", "12000.00", "novo", "12500.00"))), novaViagem);
        var iniciar = op(g, "INICIAR_VIAGEM", "VIAGEM", viagem, Map.of("kmInicial", 50_000,
            "dataSaida", Cenario.hoje().toString(), "justificativa", "Motorista sem celular, avisou no pátio"), novaViagem);
        var modelo = op(g, "ALTERAR_CAMINHAO", "CAMINHAO", caminhao, Map.of("campos",
            Map.of("modelo", Map.of("base", "Scania R450", "novo", "Scania R450 A6x2"))), novoCaminhao);
        var estornar = op(g, "ESTORNAR_RECEBIMENTO", "RECEBIMENTO", recebimento,
            Map.of("motivo", "Lançado em duplicidade"), receber);

        JsonNode r = push(g, novoCaminhao, novaViagem, receber, frete, iniciar, modelo, estornar);
        for (JsonNode x : r) {
            assertThat(x.get("situacao").asString()).as(x.toString()).isEqualTo("ACEITA");
        }
        JsonNode ficha = api.ler(api.getCom(c.gestor(), "/api/gestor/viagens/" + viagem));
        assertThat(ficha.get("status").asString()).isEqualTo("EM_ANDAMENTO");
        assertThat(ficha.get("valorFrete").asString()).isEqualTo("12500.00");
        assertThat(ficha.get("totalRecebido").asString()).isEqualTo("0.00");
        assertThat(ficha.get("caminhao").get("modelo").asString()).isEqualTo("Scania R450 A6x2");
        JsonNode recebimentos = api.ler(api.getCom(c.gestor(), "/api/gestor/viagens/" + viagem + "/recebimentos"));
        assertThat(recebimentos.get(0).get("estornado").asBoolean()).isTrue();

        // Repetir o lote inteiro (a conexão caiu antes da resposta) não duplica nada.
        for (JsonNode x : push(g, novoCaminhao, novaViagem, receber, frete, iniciar, modelo, estornar)) {
            assertThat(x.get("repetida").asBoolean()).isTrue();
        }
        assertThat(jdbc.sql("SELECT count(*) FROM caminhoes WHERE id = :id").param("id", UUID.fromString(caminhao))
            .query(Long.class).single()).isEqualTo(1);

        // Desativar com viagem em andamento é recusado (C5), como na tela.
        JsonNode desativar = push(g, op(g, "DESATIVAR_CAMINHAO", "CAMINHAO", caminhao, Map.of())).get(0);
        assertThat(desativar.get("codigo").asString()).isEqualTo("CAMINHAO_EM_VIAGEM");
    }

    /** Caminhão não tem tela de conflitos: mudança no mesmo campo vinda de dois aparelhos é recusada e explicada. */
    @Test
    void edicaoDeCaminhaoNoMesmoCampoERecusadaComExplicacao() throws Exception {
        var g1 = c.gestorNoAparelho();
        var g2 = c.gestorNoAparelho();
        String caminhao = c.caminhao(80_000).get("id").asString();
        String modelo = api.ler(api.getCom(c.gestor(), "/api/gestor/caminhoes/" + caminhao)).get("modelo").asString();
        push(g1, op(g1, "ALTERAR_CAMINHAO", "CAMINHAO", caminhao, Map.of("campos",
            Map.of("modelo", Map.of("base", modelo, "novo", "Volvo FH 540")))));
        JsonNode r = push(g2, op(g2, "ALTERAR_CAMINHAO", "CAMINHAO", caminhao, Map.of("campos",
            Map.of("modelo", Map.of("base", modelo, "novo", "Volvo FH 500"))))).get(0);
        assertThat(r.get("situacao").asString()).isEqualTo("REJEITADA");
        assertThat(r.get("codigo").asString()).isEqualTo("CAMINHAO_ALTERADO");
        assertThat(r.get("sugestao").asString()).isNotBlank();
    }

    /** O papel é conferido por operação: motorista não cria viagem, nem recebimento, nem caminhão. */
    @Test
    void motoristaNaoFazOperacoesDoGestorPeloPush() throws Exception {
        var m = c.motorista("Sem permissão");
        String viagem = c.viagem(m, "5000.00").get("viagem").get("id").asString();
        JsonNode r = push(m,
            op(m, "CRIAR_CAMINHAO", "CAMINHAO", UUID.randomUUID().toString(), Map.of("placa", Cenario.placaAleatoria(),
                "modelo", "X", "ano", "2020", "capacidadeKg", "1000.00")),
            op(m, "REGISTRAR_RECEBIMENTO", "RECEBIMENTO", UUID.randomUUID().toString(), Map.of("viagemId", viagem,
                "valor", "10.00", "data", Cenario.hoje().toString(), "forma", "PIX")),
            op(m, "CANCELAR_VIAGEM", "VIAGEM", viagem, Map.of("motivo", "Não quero mais")));
        for (JsonNode x : r) {
            assertThat(x.get("codigo").asString()).as(x.toString()).isEqualTo("PERMISSAO_NEGADA");
        }
        assertThat(api.ler(api.getCom(c.gestor(), "/api/gestor/viagens/" + viagem)).get("status").asString())
            .isEqualTo("PLANEJADA");
    }

    // ---------------------------------------------------------------- apoio

    Map<String, Object> op(ClienteApi.Sessao s, String tipo, String entidade, String entidadeId,
                           Map<String, Object> dados, Map<?, ?>... dependeDe) {
        Map<String, Object> op = new LinkedHashMap<>();
        op.put("id", UUID.randomUUID().toString());
        op.put("usuarioId", s.usuarioId().toString());
        op.put("dispositivoId", s.identificadorAparelho().toString());
        op.put("tipo", tipo);
        op.put("entidade", entidade);
        op.put("entidadeId", entidadeId);
        op.put("dependeDe", java.util.Arrays.stream(dependeDe).map(d -> d.get("id").toString()).toList());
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

    JsonNode pull(ClienteApi.Sessao s, String cursor) throws Exception {
        return api.ler(api.getCom(s.tokenAcesso(), "/api/sync/pull" + (cursor == null ? "" : "?cursor=" + cursor))
            .andExpect(status().isOk()));
    }

    Map<String, JsonNode> carregarTudo(ClienteApi.Sessao s) throws Exception {
        Map<String, JsonNode> r = new LinkedHashMap<>();
        JsonNode p = pull(s, null);
        r.putAll(porChave(p));
        while (p.get("temMais").asBoolean()) {
            p = pull(s, p.get("cursor").asString());
            r.putAll(porChave(p));
        }
        return r;
    }

    String cursorFinal(ClienteApi.Sessao s) throws Exception {
        JsonNode p = pull(s, null);
        while (p.get("temMais").asBoolean()) {
            p = pull(s, p.get("cursor").asString());
        }
        return p.get("cursor").asString();
    }

    static Map<String, JsonNode> porChave(JsonNode pagina) {
        Map<String, JsonNode> r = new LinkedHashMap<>();
        pagina.get("alteracoes").forEach(a -> r.put(a.get("entidade").asString() + ":" + a.get("id").asString(), a));
        return r;
    }

    static JsonNode item(JsonNode lista, String id) {
        for (JsonNode n : lista) {
            if (n.get("id").asString().equals(id)) {
                return n;
            }
        }
        throw new AssertionError("não está na lista: " + id);
    }
}
