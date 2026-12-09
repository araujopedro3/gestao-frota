package br.com.gestaofrota.operacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.gestaofrota.PostgresTeste;
import br.com.gestaofrota.RelogioDeTeste;
import br.com.gestaofrota.usuarios.ClienteApi;
import java.math.BigDecimal;
import java.util.HashMap;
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

/** Despesas (DS1–DS8) e recebimentos (R1–R6) pela API real, com PostgreSQL real. */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresTeste.class, RelogioDeTeste.Config.class})
@TestPropertySource(properties = "teste.banco=operacao")
class FinanceiroIntegracaoTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    Cenario c;
    ClienteApi api;

    @BeforeEach
    void preparar() {
        c = new Cenario(mvc, jdbc);
        api = c.api;
    }

    // ---------------------------------------------------------------- recebimentos

    @Test
    void recebimentosNaoPassamDoFreteEFreteNaoFicaAbaixoDoRecebido() throws Exception {
        var m = c.motorista("Rec");
        JsonNode v = c.viagem(m, "10000.00").get("viagem");
        String id = v.get("id").asString();
        String url = "/api/gestor/viagens/" + id + "/recebimentos";

        JsonNode adiantamento = api.ler(api.postCom(c.gestor(), url, receb("6000.00"))
            .andExpect(status().isCreated()));
        api.postCom(c.gestor(), url, receb("4000.01")).andExpect(status().isUnprocessableContent())
            .andExpect(jsonPath("$.codigo").value("RECEBIDO_ACIMA_DO_FRETE"))
            .andExpect(jsonPath("$.detail").value("Este valor passaria do frete. Falta receber R$ 4.000,00."));
        api.postCom(c.gestor(), url, receb("0.00")).andExpect(status().isBadRequest());
        api.postCom(c.gestor(), url, receb("10,00")).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.codigo").value("VALOR_INVALIDO"));
        api.postCom(c.gestor(), url, receb("1.005")).andExpect(status().isBadRequest());

        // R5: frete abaixo dos 6000 recebidos é recusado.
        api.patchCom(c.gestor(), "/api/gestor/viagens/" + id, Map.of("versao", v.get("versao").asLong(),
                "valorFrete", "5999.99"))
            .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.codigo").value("FRETE_ABAIXO_DO_RECEBIDO"));

        // R4: estornou, liberou.
        api.postCom(c.gestor(), "/api/gestor/recebimentos/" + adiantamento.get("id").asString() + "/estornar",
            Map.of("motivo", "Pix devolvido pelo banco")).andExpect(status().isOk())
            .andExpect(jsonPath("$.estornado").value(true));
        api.patchCom(c.gestor(), "/api/gestor/viagens/" + id, Map.of("versao", v.get("versao").asLong(),
            "valorFrete", "5999.99")).andExpect(status().isOk());

        JsonNode ficha = api.ler(api.getCom(c.gestor(), "/api/gestor/viagens/" + id));
        assertThat(ficha.get("totalRecebido").asString()).isEqualTo("0.00");
        assertThat(api.ler(api.getCom(c.gestor(), url)).size()).isEqualTo(1); // o estornado continua listado
    }

    /** R3: dois recebimentos de 6000 ao mesmo tempo num frete de 10000. A soma nunca pode passar do frete. */
    @Test
    void doisRecebimentosSimultaneosNaoUltrapassamOFrete() throws Exception {
        var m = c.motorista("Rec simultâneo");
        String id = c.viagem(m, "10000.00").get("viagem").get("id").asString();
        String url = "/api/gestor/viagens/" + id + "/recebimentos";
        String gestor = c.gestor();
        List<Integer> status = ViagensIntegracaoTest.juntos(5, i -> api.postCom(gestor, url, receb("6000.00"))
            .andReturn().getResponse().getStatus());
        assertThat(status).filteredOn(s -> s == 201).hasSize(1);
        assertThat(status).filteredOn(s -> s == 422).hasSize(4);
        BigDecimal soma = jdbc.sql("SELECT coalesce(sum(valor), 0) FROM recebimentos WHERE viagem_id = :v "
            + "AND cancelado_em IS NULL").param("v", UUID.fromString(id)).query(BigDecimal.class).single();
        assertThat(soma).isEqualByComparingTo("6000.00");
    }

    @Test
    void viagemCanceladaNaoRecebeMasPermiteEstorno() throws Exception {
        var m = c.motorista("Rec cancelada");
        String id = c.viagem(m, "3000.00").get("viagem").get("id").asString();
        String url = "/api/gestor/viagens/" + id + "/recebimentos";
        String rec = api.ler(api.postCom(c.gestor(), url, receb("1000.00"))).get("id").asString();
        api.postCom(c.gestor(), "/api/gestor/viagens/" + id + "/cancelar", Map.of("motivo", "Carga cancelada"))
            .andExpect(status().isOk());
        api.postCom(c.gestor(), url, receb("500.00")).andExpect(status().isUnprocessableContent())
            .andExpect(jsonPath("$.codigo").value("VIAGEM_CANCELADA"));
        api.postCom(c.gestor(), "/api/gestor/recebimentos/" + rec + "/estornar",
            Map.of("motivo", "Devolvido ao cliente")).andExpect(status().isOk());
    }

    @Test
    void motoristaNaoAlcancaRecebimentos() throws Exception {
        var m = c.motorista("Curioso");
        String id = c.viagem(m, "3000.00").get("viagem").get("id").asString();
        api.getCom(m.tokenAcesso(), "/api/gestor/viagens/" + id + "/recebimentos").andExpect(status().isForbidden());
        api.postCom(m.tokenAcesso(), "/api/gestor/viagens/" + id + "/recebimentos", receb("1.00"))
            .andExpect(status().isForbidden());
    }

    // ---------------------------------------------------------------- despesas

    @Test
    void motoristaLancaDespesaSoComViagemEmAndamento() throws Exception {
        var m = c.motorista("Despesas");
        String id = c.viagem(m, "10000.00").get("viagem").get("id").asString();
        String url = "/api/motorista/viagens/" + id + "/despesas";

        api.postCom(m.tokenAcesso(), url, despesa("PEDAGIO", "85.40", null)).andExpect(status().isUnprocessableContent())
            .andExpect(jsonPath("$.codigo").value("VIAGEM_NAO_EM_ANDAMENTO"));
        c.iniciar(m, id, 100_000);

        JsonNode diesel = api.ler(api.postCom(m.tokenAcesso(), url, despesa("COMBUSTIVEL", "3000.00", "480.5"))
            .andExpect(status().isCreated()));
        assertThat(diesel.get("despesa").get("litros").asString()).isEqualTo("480.5");
        assertThat(diesel.get("avisos").size()).isZero();
        api.postCom(m.tokenAcesso(), url, despesa("PEDAGIO", "600.00", null)).andExpect(status().isCreated());
        // DS3: litros só em combustível.
        api.postCom(m.tokenAcesso(), url, despesa("PEDAGIO", "10.00", "5")).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.codigo").value("LITROS_INVALIDOS"));
        // DS7: data fora do período é aviso, não bloqueio.
        var antiga = despesa("ALIMENTACAO", "45.00", null);
        antiga.put("data", Cenario.hoje().minusDays(10).toString());
        JsonNode fora = api.ler(api.postCom(m.tokenAcesso(), url, antiga).andExpect(status().isCreated()));
        assertThat(fora.get("avisos").toString()).contains("DATA_FORA_DO_PERIODO");
        api.postCom(m.tokenAcesso(), "/api/motorista/despesas/" + fora.get("despesa").get("id").asString()
            + "/cancelar", Map.of("motivo", "Lancei na viagem errada")).andExpect(status().isOk());

        // Despesa do gestor: conta no total; desde a Fase 10 (D-051) o motorista a vê, marcada, mas não mexe nela.
        JsonNode adm = api.ler(api.postCom(c.gestor(), "/api/gestor/viagens/" + id + "/despesas",
            despesa("MANUTENCAO", "1.00", null)).andExpect(status().isCreated()));
        JsonNode doMotorista = api.ler(api.getCom(m.tokenAcesso(), url).andExpect(status().isOk()));
        assertThat(doMotorista.size()).isEqualTo(4);
        String admId = adm.get("despesa").get("id").asString();
        for (JsonNode d : doMotorista) {
            assertThat(d.get("lancadaPorVoce").asBoolean()).as(d.toString()).isEqualTo(!d.get("id").asString().equals(admId));
        }
        assertThat(adm.get("despesa").has("lancadaPorVoce")).as("o gestor não recebe a marca").isFalse();
        api.postCom(m.tokenAcesso(), "/api/motorista/despesas/" + admId + "/cancelar",
            Map.of("motivo", "Não é minha não")).andExpect(status().isUnprocessableContent())
            .andExpect(jsonPath("$.codigo").value("DESPESA_DE_OUTRA_PESSOA"));

        JsonNode ficha = api.ler(api.getCom(c.gestor(), "/api/gestor/viagens/" + id));
        assertThat(ficha.get("totalDespesas").asString()).isEqualTo("3601.00");

        // DS5 e DS8: viagem concluída. Motorista não altera mais; gestor só com justificativa.
        c.finalizar(m, id, 101_250);
        String dieselId = diesel.get("despesa").get("id").asString();
        api.postCom(m.tokenAcesso(), "/api/motorista/despesas/" + dieselId + "/cancelar",
            Map.of("motivo", "Quero cancelar")).andExpect(status().isUnprocessableContent());
        var correcao = new HashMap<String, Object>(Map.of("versao", 0, "categoria", "COMBUSTIVEL", "valor", "2999.00",
            "litros", "480.5", "data", Cenario.hoje().toString()));
        api.patchCom(c.gestor(), "/api/gestor/despesas/" + dieselId, correcao).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.codigo").value("JUSTIFICATIVA_OBRIGATORIA"));
        correcao.put("justificativa", "Nota fiscal conferida");
        api.patchCom(c.gestor(), "/api/gestor/despesas/" + dieselId, correcao).andExpect(status().isOk());
        api.patchCom(c.gestor(), "/api/gestor/despesas/" + dieselId, correcao).andExpect(status().isConflict());

        // Ninguém apaga despesa, nem direto no banco.
        assertThatThrownBy(() -> jdbc.sql("DELETE FROM despesas WHERE id = :id")
            .param("id", UUID.fromString(dieselId)).update()).isNotNull();
    }

    // ---------------------------------------------------------------- apoio

    private static Map<String, Object> receb(String valor) {
        return Map.of("valor", valor, "data", Cenario.hoje().toString(), "forma", "PIX");
    }

    private static Map<String, Object> despesa(String categoria, String valor, String litros) {
        Map<String, Object> m = new HashMap<>();
        m.put("categoria", categoria);
        m.put("valor", valor);
        m.put("data", Cenario.hoje().toString());
        if (litros != null) {
            m.put("litros", litros);
        }
        return m;
    }
}
