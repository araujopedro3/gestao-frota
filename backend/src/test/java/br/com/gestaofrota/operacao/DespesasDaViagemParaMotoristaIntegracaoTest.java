package br.com.gestaofrota.operacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.gestaofrota.PostgresTeste;
import br.com.gestaofrota.RelogioDeTeste;
import br.com.gestaofrota.usuarios.ClienteApi;
import java.util.HashMap;
import java.util.Map;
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

/** Fase 10, etapa 10.4 (D-051): o motorista vê todas as despesas da viagem dele, e só da viagem dele. */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresTeste.class, RelogioDeTeste.Config.class})
@TestPropertySource(properties = "teste.banco=operacao")
class DespesasDaViagemParaMotoristaIntegracaoTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    Cenario c;
    ClienteApi api;

    @BeforeEach
    void preparar() {
        c = new Cenario(mvc, jdbc);
        api = c.api;
    }

    private static Map<String, Object> despesa(String categoria, String valor) {
        return new HashMap<>(Map.of("categoria", categoria, "valor", valor, "data", Cenario.hoje().toString()));
    }

    private String lancar(String token, String rota, String viagem, Map<String, Object> d) throws Exception {
        return api.ler(api.postCom(token, rota + viagem + "/despesas", d).andExpect(status().isCreated()))
            .get("despesa").get("id").asString();
    }

    private JsonNode lista(ClienteApi.Sessao m, String viagem) throws Exception {
        return api.ler(api.getCom(m.tokenAcesso(), "/api/motorista/viagens/" + viagem + "/despesas")
            .andExpect(status().isOk()));
    }

    private static Map<String, JsonNode> porId(JsonNode lista) {
        Map<String, JsonNode> r = new HashMap<>();
        lista.forEach(d -> r.put(d.get("id").asString(), d));
        return r;
    }

    @Test
    void motoristaVeAsDoGestorEAsCanceladasMasNadaDeOutraViagem() throws Exception {
        var m = c.motorista("Motorista Vê Tudo");
        var outro = c.motorista("Outro Motorista");
        String v = c.viagem(m, "8000.00").get("viagem").get("id").asString();
        String w = c.viagem(outro, "8000.00").get("viagem").get("id").asString();
        c.iniciar(m, v, 100_000);
        c.iniciar(outro, w, 100_000);

        String minha = lancar(m.tokenAcesso(), "/api/motorista/viagens/", v, despesa("PEDAGIO", "40.00"));
        String doGestor = lancar(c.gestor(), "/api/gestor/viagens/", v, despesa("MANUTENCAO", "500.00"));
        String cancelada = lancar(m.tokenAcesso(), "/api/motorista/viagens/", v, despesa("ALIMENTACAO", "35.00"));
        api.postCom(c.gestor(), "/api/gestor/despesas/" + cancelada + "/cancelar", Map.of("motivo", "Nota em duplicidade"))
            .andExpect(status().isOk());
        String deOutraViagem = lancar(c.gestor(), "/api/gestor/viagens/", w, despesa("PEDAGIO", "99.00"));

        Map<String, JsonNode> d = porId(lista(m, v));
        assertThat(d.keySet()).containsExactlyInAnyOrder(minha, doGestor, cancelada);
        assertThat(d.get(minha).get("lancadaPorVoce").asBoolean()).isTrue();
        assertThat(d.get(doGestor).get("lancadaPorVoce").asBoolean()).isFalse();
        assertThat(d.get(cancelada).get("cancelada").asBoolean()).isTrue();
        assertThat(d.get(cancelada).get("motivoCancelamento").asString()).isEqualTo("Nota em duplicidade");

        // Nada de outra viagem, nem pela API, nem pelo pull; e nenhuma chave financeira proibida.
        api.getCom(m.tokenAcesso(), "/api/motorista/viagens/" + w + "/despesas").andExpect(status().isNotFound());
        JsonNode pull = api.ler(api.getCom(m.tokenAcesso(), "/api/sync/pull").andExpect(status().isOk()));
        assertThat(pull.toString()).contains(doGestor).doesNotContain(deOutraViagem);
        for (JsonNode item : pull.get("alteracoes")) {
            if (!item.get("entidade").asString().equals("DESPESA")) {
                ViagensIntegracaoTest.assertSemChavesProibidas(item);   // a despesa tem o próprio motivoCancelamento
            }
        }
        assertThat(pull.toString()).doesNotContain("\"valorFrete\"").doesNotContain("\"totalDespesas\"")
            .doesNotContain("\"totalRecebido\"").doesNotContain("8000.00");
    }

    @Test
    void naTrocaDeMotoristaAsDespesasVaoParaONovoESaemDoAnterior() throws Exception {
        var antes = c.motorista("Motorista Antes");
        var depois = c.motorista("Motorista Depois");
        String v = c.viagem(antes, "8000.00").get("viagem").get("id").asString();
        c.iniciar(antes, v, 100_000);
        String dele = lancar(antes.tokenAcesso(), "/api/motorista/viagens/", v, despesa("COMBUSTIVEL", "900.00"));
        String doGestor = lancar(c.gestor(), "/api/gestor/viagens/", v, despesa("PEDAGIO", "60.00"));
        String cursorAntes = api.ler(api.getCom(antes.tokenAcesso(), "/api/sync/pull")).get("cursor").asString();
        String cursorDepois = api.ler(api.getCom(depois.tokenAcesso(), "/api/sync/pull")).get("cursor").asString();

        long versao = api.ler(api.getCom(c.gestor(), "/api/gestor/viagens/" + v)).get("versao").asLong();
        api.patchCom(c.gestor(), "/api/gestor/viagens/" + v, Map.of("versao", versao,
            "motoristaId", depois.usuarioId().toString(), "justificativa", "Motorista passou mal na estrada"))
            .andExpect(status().isOk());

        // O novo recebe as despesas pelo pull incremental, já com a marca de quem lançou.
        JsonNode novo = api.ler(api.getCom(depois.tokenAcesso(), "/api/sync/pull?cursor=" + cursorDepois));
        Map<String, JsonNode> recebidas = new HashMap<>();
        novo.get("alteracoes").forEach(a -> recebidas.put(a.get("id").asString(), a));
        assertThat(recebidas).containsKeys(dele, doGestor);
        assertThat(recebidas.get(dele).get("tipo").asString()).isEqualTo("ATUALIZADA");
        assertThat(recebidas.get(dele).get("dados").get("lancadaPorVoce").asBoolean()).isFalse();

        // O anterior recebe REMOVIDA para as duas e não acessa mais a lista.
        JsonNode velho = api.ler(api.getCom(antes.tokenAcesso(), "/api/sync/pull?cursor=" + cursorAntes));
        Map<String, String> tipos = new HashMap<>();
        velho.get("alteracoes").forEach(a -> tipos.put(a.get("id").asString(), a.get("tipo").asString()));
        assertThat(tipos).containsEntry(dele, "REMOVIDA").containsEntry(doGestor, "REMOVIDA");
        api.getCom(antes.tokenAcesso(), "/api/motorista/viagens/" + v + "/despesas").andExpect(status().isNotFound());
    }
}
