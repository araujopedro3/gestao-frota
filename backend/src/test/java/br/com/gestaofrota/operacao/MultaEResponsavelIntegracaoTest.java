package br.com.gestaofrota.operacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.gestaofrota.PostgresTeste;
import br.com.gestaofrota.RelogioDeTeste;
import br.com.gestaofrota.usuarios.ClienteApi;
import java.util.HashMap;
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
 * Fase 10, etapa 10.2 (V7, D-049): categorias "Troca de peças" e "Reparos" e o responsável pela multa.
 * Regra do dono: o motorista só vê o responsável quando é ele mesmo, e aí a multa entra nas despesas dele.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresTeste.class, RelogioDeTeste.Config.class})
@TestPropertySource(properties = "teste.banco=operacao")
class MultaEResponsavelIntegracaoTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    Cenario c;
    ClienteApi api;

    @BeforeEach
    void preparar() {
        c = new Cenario(mvc, jdbc);
        api = c.api;
    }

    private String viagemEmAndamento(ClienteApi.Sessao m) throws Exception {
        String v = c.viagem(m, "8000.00").get("viagem").get("id").asString();
        c.iniciar(m, v, 100_000);
        return v;
    }

    private Map<String, Object> despesa(String categoria, String valor, UUID responsavel) {
        Map<String, Object> d = new HashMap<>(Map.of("categoria", categoria, "valor", valor,
            "data", Cenario.hoje().toString()));
        if (responsavel != null) {
            d.put("responsavelId", responsavel.toString());
        }
        return d;
    }

    private String lancarGestor(String viagem, Map<String, Object> d) throws Exception {
        return api.ler(api.postCom(c.gestor(), "/api/gestor/viagens/" + viagem + "/despesas", d)
            .andExpect(status().isCreated())).get("despesa").get("id").asString();
    }

    private JsonNode doMotorista(ClienteApi.Sessao m, String viagem) throws Exception {
        return api.ler(api.getCom(m.tokenAcesso(), "/api/motorista/viagens/" + viagem + "/despesas")
            .andExpect(status().isOk()));
    }

    private JsonNode corrigirGestor(String despesa, Map<String, Object> mudancas) throws Exception {
        JsonNode atual = api.ler(api.getCom(c.gestor(), "/api/gestor/viagens/" + jdbc.sql(
            "SELECT viagem_id::text FROM despesas WHERE id = :id").param("id", UUID.fromString(despesa))
            .query(String.class).single() + "/despesas"));
        JsonNode d = null;
        for (JsonNode x : atual) {
            if (x.get("id").asString().equals(despesa)) {
                d = x;
            }
        }
        Map<String, Object> corpo = new HashMap<>(Map.of("versao", d.get("versao").asLong(),
            "categoria", d.get("categoria").asString(), "valor", d.get("valor").asString(),
            "data", d.get("data").asString()));
        corpo.putAll(mudancas);
        return api.ler(api.patchCom(c.gestor(), "/api/gestor/despesas/" + despesa, corpo).andExpect(status().isOk()));
    }

    // ---------------------------------------------------------------- categorias novas

    @Test
    void trocaDePecasEReparosSaoAceitas() throws Exception {
        var m = c.motorista("Motorista Oficina");
        String v = viagemEmAndamento(m);
        lancarGestor(v, despesa("TROCA_PECAS", "850.00", null));
        api.postCom(m.tokenAcesso(), "/api/motorista/viagens/" + v + "/despesas", despesa("REPARO", "300.00", null))
            .andExpect(status().isCreated());
        assertThat(jdbc.sql("SELECT count(*) FROM despesas WHERE viagem_id = :v AND categoria IN ('TROCA_PECAS', 'REPARO')")
            .param("v", UUID.fromString(v)).query(Long.class).single()).isEqualTo(2);
    }

    // ---------------------------------------------------------------- responsável

    @Test
    void multaDoProprioMotoristaEntraNasDespesasDeleComOResponsavel() throws Exception {
        var m = c.motorista("Motorista Multado");
        String v = viagemEmAndamento(m);
        String multa = lancarGestor(v, despesa("MULTA", "293.47", m.usuarioId()));

        JsonNode lista = doMotorista(m, v);
        assertThat(lista).hasSize(1);
        assertThat(lista.get(0).get("id").asString()).isEqualTo(multa);
        assertThat(lista.get(0).get("responsavelId").asString()).isEqualTo(m.usuarioId().toString());

        // Também pela sincronização, no mesmo formato da API online.
        JsonNode pull = api.ler(api.getCom(m.tokenAcesso(), "/api/sync/pull").andExpect(status().isOk()));
        JsonNode item = null;
        for (JsonNode a : pull.get("alteracoes")) {
            if (a.get("id").asString().equals(multa)) {
                item = a;
            }
        }
        assertThat(item).as("a multa chega no pull").isNotNull();
        assertThat(item.get("dados")).isEqualTo(lista.get(0));

        // Mesmo sendo dele, quem lançou foi o gestor: o motorista não corrige nem cancela (DS5).
        api.postCom(m.tokenAcesso(), "/api/motorista/despesas/" + multa + "/cancelar", Map.of("motivo", "Não fui eu"))
            .andExpect(status().isUnprocessableContent());
    }

    @Test
    void quandoOGestorTrocaOResponsavelOMotoristaContinuaVendoAMultaSemONome() throws Exception {
        var m = c.motorista("Motorista Trocado");
        var outro = c.motorista("Motorista Responsável De Verdade");
        String v = viagemEmAndamento(m);
        String multa = lancarGestor(v, despesa("MULTA", "195.23", m.usuarioId()));
        String cursor = api.ler(api.getCom(m.tokenAcesso(), "/api/sync/pull")).get("cursor").asString();

        corrigirGestor(multa, Map.of("responsavelId", outro.usuarioId().toString(),
            "justificativa", "Multa era do outro motorista"));

        // Fase 10 (D-051): a multa é da viagem dele, então continua visível, mas sem o nome do outro responsável.
        JsonNode lista = doMotorista(m, v);
        assertThat(lista).hasSize(1);
        assertThat(lista.get(0).get("responsavelId").isNull()).isTrue();
        JsonNode inc = api.ler(api.getCom(m.tokenAcesso(), "/api/sync/pull?cursor=" + cursor));
        assertThat(inc.get("alteracoes").toString()).contains(multa).doesNotContain(outro.usuarioId().toString());
        // O gestor continua vendo, com o responsável novo.
        JsonNode doGestor = api.ler(api.getCom(c.gestor(), "/api/gestor/viagens/" + v + "/despesas"));
        assertThat(doGestor.get(0).get("responsavelId").asString()).isEqualTo(outro.usuarioId().toString());
    }

    @Test
    void multaLancadaPeloMotoristaComOutroResponsavelContinuaVisivelSemONome() throws Exception {
        var m = c.motorista("Motorista Que Lançou");
        var outro = c.motorista("Outro Responsável");
        String v = viagemEmAndamento(m);
        String multa = api.ler(api.postCom(m.tokenAcesso(), "/api/motorista/viagens/" + v + "/despesas",
            despesa("MULTA", "130.16", null)).andExpect(status().isCreated())).get("despesa").get("id").asString();

        corrigirGestor(multa, Map.of("responsavelId", outro.usuarioId().toString()));

        JsonNode lista = doMotorista(m, v);
        assertThat(lista).hasSize(1);
        assertThat(lista.get(0).get("responsavelId").isNull()).as("não vê quem é o responsável").isTrue();
    }

    @Test
    void motoristaNaoDefineResponsavelNemOnlineNemPelaFila() throws Exception {
        var m = c.motorista("Motorista Sem Poder");
        String v = viagemEmAndamento(m);
        api.postCom(m.tokenAcesso(), "/api/motorista/viagens/" + v + "/despesas", despesa("MULTA", "88.38", m.usuarioId()))
            .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.codigo").value("RESPONSAVEL_SO_GESTOR"));

        Map<String, Object> dados = new HashMap<>(despesa("MULTA", "88.38", m.usuarioId()));
        dados.put("viagemId", v);
        Map<String, Object> op = new HashMap<>(Map.of("id", UUID.randomUUID().toString(),
            "usuarioId", m.usuarioId().toString(), "dispositivoId", m.identificadorAparelho().toString(),
            "tipo", "REGISTRAR_DESPESA", "entidade", "DESPESA", "entidadeId", UUID.randomUUID().toString(),
            "dependeDe", java.util.List.of(), "criadoEmDispositivo", "2026-12-09T12:00:00Z", "versaoFormato", 1,
            "dados", dados));
        JsonNode r = api.ler(api.postCom(m.tokenAcesso(), "/api/sync/push", Map.of("operacoes", java.util.List.of(op)))
            .andExpect(status().isOk())).get("resultados").get(0);
        assertThat(r.get("situacao").asString()).isEqualTo("REJEITADA");
        assertThat(r.toString()).contains("RESPONSAVEL_SO_GESTOR");
    }

    @Test
    void responsavelInexistenteERecusado() throws Exception {
        var m = c.motorista("Motorista Inexistente");
        String v = viagemEmAndamento(m);
        api.postCom(c.gestor(), "/api/gestor/viagens/" + v + "/despesas", despesa("MULTA", "50.00", UUID.randomUUID()))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.codigo").value("RESPONSAVEL_INVALIDO"));
    }

    @Test
    void trocarACategoriaTiraOResponsavelEAAuditoriaGuardaOAntes() throws Exception {
        var m = c.motorista("Motorista Categoria");
        String v = viagemEmAndamento(m);
        String multa = lancarGestor(v, despesa("MULTA", "195.23", m.usuarioId()));

        JsonNode r = corrigirGestor(multa, Map.of("categoria", "PEDAGIO"));

        assertThat(r.get("despesa").get("responsavelId").isNull()).isTrue();
        String antes = jdbc.sql("SELECT valores_anteriores::text FROM auditoria WHERE entidade_id = :id AND operacao = 'CORRECAO'")
            .param("id", UUID.fromString(multa)).query(String.class).single();
        assertThat(antes).contains(m.usuarioId().toString());
        assertThat(doMotorista(m, v).get(0).get("responsavelId").isNull()).as("deixou de ser multa").isTrue();
    }

    @Test
    void bancoRecusaResponsavelForaDeMulta() throws Exception {
        var m = c.motorista("Motorista Banco");
        String v = viagemEmAndamento(m);
        String pedagio = lancarGestor(v, despesa("PEDAGIO", "20.00", null));
        assertThatThrownBy(() -> jdbc.sql("UPDATE despesas SET responsavel_id = :r WHERE id = :id")
            .param("r", m.usuarioId()).param("id", UUID.fromString(pedagio)).update())
            .hasMessageContaining("despesas_responsavel");
    }
}
