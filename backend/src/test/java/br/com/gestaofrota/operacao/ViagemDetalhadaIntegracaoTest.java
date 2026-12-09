package br.com.gestaofrota.operacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.gestaofrota.PostgresTeste;
import br.com.gestaofrota.RelogioDeTeste;
import br.com.gestaofrota.usuarios.ClienteApi;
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

/**
 * Fase 10, etapa 10.3 (V8): coleta e entrega detalhadas, data prevista de entrega e os valores da carga.
 * O motorista vê os detalhes (precisa chegar ao lugar certo), mas nunca o valor da carga nem os outros valores.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresTeste.class, RelogioDeTeste.Config.class})
@TestPropertySource(properties = "teste.banco=operacao")
class ViagemDetalhadaIntegracaoTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    Cenario c;
    ClienteApi api;

    @BeforeEach
    void preparar() {
        c = new Cenario(mvc, jdbc);
        api = c.api;
    }

    static Map<String, Object> detalhes() {
        Map<String, Object> d = new HashMap<>();
        d.put("coletaLocal", "Armazém Comigo");
        d.put("coletaEndereco", "Rod. BR-060, km 388");
        d.put("coletaInfo", "Portão 3, agendar com o João");
        d.put("entregaLocal", "Terminal Portuário XYZ");
        d.put("entregaEndereco", "Av. Portuária, 1000");
        d.put("entregaInfo", "Janela das 6h às 14h");
        d.put("dataPrevistaEntrega", "2026-12-20");
        d.put("valorCarga", "350000.00");
        d.put("outrosValores", "1200.50");
        d.put("outrosValoresDescricao", "Seguro da carga");
        return d;
    }

    private JsonNode criarDetalhada(ClienteApi.Sessao m) throws Exception {
        String caminhao = c.caminhao(100_000).get("id").asString();
        Map<String, Object> corpo = new HashMap<>(Cenario.dadosViagem(m.usuarioId(), caminhao, "9000.00"));
        corpo.putAll(detalhes());
        return api.ler(api.postCom(c.gestor(), "/api/gestor/viagens", corpo).andExpect(status().isCreated()))
            .get("viagem");
    }

    @Test
    void gestorVeTudoEMotoristaVeOsDetalhesSemOsValores() throws Exception {
        var m = c.motorista("Motorista Detalhes");
        JsonNode g = criarDetalhada(m);
        assertThat(g.get("coletaLocal").asString()).isEqualTo("Armazém Comigo");
        assertThat(g.get("dataPrevistaEntrega").asString()).isEqualTo("2026-12-20");
        assertThat(g.get("valorCarga").asString()).isEqualTo("350000.00");
        assertThat(g.get("outrosValores").asString()).isEqualTo("1200.50");
        assertThat(g.get("outrosValoresDescricao").asString()).isEqualTo("Seguro da carga");
        // Informativos: não mexem no frete nem nos totais.
        assertThat(g.get("valorFrete").asString()).isEqualTo("9000.00");

        String id = g.get("id").asString();
        JsonNode mv = api.ler(api.getCom(m.tokenAcesso(), "/api/motorista/viagens/" + id).andExpect(status().isOk()));
        assertThat(mv.get("entregaEndereco").asString()).isEqualTo("Av. Portuária, 1000");
        assertThat(mv.get("coletaInfo").asString()).isEqualTo("Portão 3, agendar com o João");
        assertThat(mv.get("dataPrevistaEntrega").asString()).isEqualTo("2026-12-20");
        assertThat(mv.has("valorCarga") || mv.has("outrosValores") || mv.has("outrosValoresDescricao")).isFalse();
        assertThat(mv.toString()).doesNotContain("350000").doesNotContain("Seguro da carga");

        // Pelo pull, o mesmo formato da API, também sem os valores.
        JsonNode pull = api.ler(api.getCom(m.tokenAcesso(), "/api/sync/pull").andExpect(status().isOk()));
        JsonNode item = null;
        for (JsonNode a : pull.get("alteracoes")) {
            if (a.get("id").asString().equals(id)) {
                item = a.get("dados");
            }
        }
        assertThat(item).isNotNull();
        assertThat(item.get("entregaLocal").asString()).isEqualTo("Terminal Portuário XYZ");
        assertThat(item.toString()).doesNotContain("350000").doesNotContain("Seguro da carga");
    }

    @Test
    void viagemSemDetalhesContinuaValendo() throws Exception {
        var m = c.motorista("Motorista Simples");
        JsonNode v = c.viagem(m, "5000.00").get("viagem");
        assertThat(v.get("coletaLocal").isNull()).isTrue();
        assertThat(v.get("valorCarga").isNull()).isTrue();
        assertThat(v.get("dataPrevistaEntrega").isNull()).isTrue();
    }

    @Test
    void valorNegativoETextoLongoSaoRecusados() throws Exception {
        var m = c.motorista("Motorista Validação");
        String caminhao = c.caminhao(100_000).get("id").asString();
        Map<String, Object> corpo = new HashMap<>(Cenario.dadosViagem(m.usuarioId(), caminhao, "9000.00"));
        corpo.put("valorCarga", "-1.00");
        api.postCom(c.gestor(), "/api/gestor/viagens", corpo).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.codigo").value("VALOR_INVALIDO"));
        corpo.remove("valorCarga");
        corpo.put("entregaEndereco", "x".repeat(201));
        api.postCom(c.gestor(), "/api/gestor/viagens", corpo).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.codigo").value("TEXTO_LONGO"));
    }

    @Test
    void edicaoOnlineMudaOsDetalhesEAAuditoriaGuarda() throws Exception {
        var m = c.motorista("Motorista Edição");
        JsonNode v = criarDetalhada(m);
        String id = v.get("id").asString();
        Map<String, Object> dados = new HashMap<>(Map.of("cliente", "Cooperativa Agrícola", "origem", "Rio Verde/GO",
            "destino", "Santos/SP"));
        dados.putAll(detalhes());
        dados.put("entregaLocal", "Terminal Novo");
        dados.put("valorCarga", "360000.00");
        JsonNode r = api.ler(api.patchCom(c.gestor(), "/api/gestor/viagens/" + id,
            Map.of("versao", v.get("versao").asLong(), "dados", dados)).andExpect(status().isOk())).get("viagem");
        assertThat(r.get("entregaLocal").asString()).isEqualTo("Terminal Novo");
        assertThat(r.get("valorCarga").asString()).isEqualTo("360000.00");
        String depois = jdbc.sql("SELECT valores_posteriores::text FROM auditoria WHERE entidade_id = :id AND operacao = 'EDICAO'")
            .param("id", UUID.fromString(id)).query(String.class).single();
        assertThat(depois).contains("Terminal Novo").contains("360000.00");
    }

    @Test
    void gestorOfflineCriaEAlteraCampoACampo() throws Exception {
        var g = c.gestorNoAparelho();
        var m = c.motorista("Motorista Offline Detalhes");
        String caminhao = c.caminhao(100_000).get("id").asString();
        String viagem = UUID.randomUUID().toString();
        Map<String, Object> dv = new HashMap<>(Cenario.dadosViagem(m.usuarioId(), caminhao, "7000.00"));
        dv.putAll(detalhes());
        var criar = op(g, "CRIAR_VIAGEM", "VIAGEM", viagem, dv, List.of());
        var alterar = op(g, "ALTERAR_VIAGEM", "VIAGEM", viagem, Map.of("campos", Map.of(
            "dataPrevistaEntrega", Map.of("base", "2026-12-20", "novo", "2026-12-22"),
            "outrosValores", Map.of("base", "1200.5", "novo", "1300.00"))), List.of(criar.get("id").toString()));
        JsonNode r = api.ler(api.postCom(g.tokenAcesso(), "/api/sync/push", Map.of("operacoes", List.of(criar, alterar)))
            .andExpect(status().isOk())).get("resultados");
        for (JsonNode x : r) {
            assertThat(x.get("situacao").asString()).as(x.toString()).isEqualTo("ACEITA");
        }
        JsonNode ficha = api.ler(api.getCom(c.gestor(), "/api/gestor/viagens/" + viagem));
        assertThat(ficha.get("dataPrevistaEntrega").asString()).isEqualTo("2026-12-22");
        assertThat(ficha.get("outrosValores").asString()).isEqualTo("1300.00");
        assertThat(ficha.get("coletaLocal").asString()).isEqualTo("Armazém Comigo");
        assertThat(List.of(ficha.get("valorCarga").asString())).containsExactly("350000.00");
    }

    private static Map<String, Object> op(ClienteApi.Sessao s, String tipo, String entidade, String entidadeId,
                                          Map<String, Object> dados, List<String> dependeDe) {
        Map<String, Object> op = new HashMap<>();
        op.put("id", UUID.randomUUID().toString());
        op.put("usuarioId", s.usuarioId().toString());
        op.put("dispositivoId", s.identificadorAparelho().toString());
        op.put("tipo", tipo);
        op.put("entidade", entidade);
        op.put("entidadeId", entidadeId);
        op.put("dependeDe", dependeDe);
        op.put("criadoEmDispositivo", java.time.OffsetDateTime.now().toString());
        op.put("versaoFormato", 1);
        op.put("dados", dados);
        return op;
    }

    @Test
    void motoristaNaoAlteraOsDetalhes() throws Exception {
        var m = c.motorista("Motorista Sem Edição");
        JsonNode v = criarDetalhada(m);
        api.patchCom(m.tokenAcesso(), "/api/gestor/viagens/" + v.get("id").asString(),
            Map.of("versao", 0, "dados", detalhes())).andExpect(status().isForbidden());
    }
}
