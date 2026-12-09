package br.com.gestaofrota.operacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.gestaofrota.PostgresTeste;
import br.com.gestaofrota.RelogioDeTeste;
import br.com.gestaofrota.usuarios.ClienteApi;
import java.io.ByteArrayInputStream;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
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
 * Fase 7: o painel do gestor confere, centavo por centavo, com números calculados À MÃO para uma frota montada
 * aqui. O banco é compartilhado com as outras classes de teste (a ordem muda no CI): por isso todo filtro usa um
 * caminhão criado só para este teste.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresTeste.class, RelogioDeTeste.Config.class})
@TestPropertySource(properties = "teste.banco=operacao")
class PainelIntegracaoTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    Cenario c;
    ClienteApi api;

    final LocalDate hoje = Cenario.hoje();
    final LocalDate mesPassado = hoje.minusMonths(1).withDayOfMonth(1);

    @BeforeEach
    void preparar() {
        c = new Cenario(mvc, jdbc);
        api = c.api;
    }

    /**
     * A frota do teste (caminhão C, KM 100.000):
     * <ul>
     *   <li>V1, Ana, frete 10.000,00, concluída no MÊS PASSADO, 1.000 km: combustível 3.000,00 com 400 L, pedágio
     *       600,00, uma despesa de 999,99 CANCELADA; recebido 6.000,00 e 100,00 ESTORNADO.</li>
     *   <li>V2, Beto, frete 5.000,00, concluída HOJE, 500 km: alimentação 45,50, sem litros.</li>
     *   <li>V3, Ana, frete 7.000,00, EM ANDAMENTO: pedágio 20,00 hoje.</li>
     *   <li>V5, Beto, frete 8.000,00, CANCELADA: despesa administrativa de 50,00 hoje.</li>
     *   <li>V4, Beto, frete 2.000,00, PLANEJADA.</li>
     * </ul>
     */
    @Test
    void painelConfereComAsContasFeitasAMao() throws Exception {
        var ana = c.motorista("Ana Painel");
        var beto = c.motorista("Beto Painel");
        String cam = c.caminhao(100_000).get("id").asString();

        String v1 = criar(ana, cam, "10000.00");
        transicao(v1, "iniciar", 100_000, mesPassado);
        despesaGestor(v1, "COMBUSTIVEL", "3000.00", "400.000", mesPassado);
        despesaGestor(v1, "PEDAGIO", "600.00", null, mesPassado);
        String errada = despesaGestor(v1, "OUTROS", "999.99", null, mesPassado);
        api.postCom(c.gestor(), "/api/gestor/despesas/" + errada + "/cancelar", Map.of("motivo", "Lançada duas vezes"))
            .andExpect(status().isOk());
        transicao(v1, "finalizar", 101_000, mesPassado.plusDays(2));
        recebimento(v1, "6000.00");
        String estorno = recebimento(v1, "100.00");
        api.postCom(c.gestor(), "/api/gestor/recebimentos/" + estorno + "/estornar", Map.of("motivo", "Valor errado"))
            .andExpect(status().isOk());

        String v2 = criar(beto, cam, "5000.00");
        transicao(v2, "iniciar", 101_000, hoje);
        despesaGestor(v2, "ALIMENTACAO", "45.50", null, hoje);
        transicao(v2, "finalizar", 101_500, hoje);

        String v5 = criar(beto, cam, "8000.00");
        api.postCom(c.gestor(), "/api/gestor/viagens/" + v5 + "/cancelar", Map.of("motivo", "Cliente desistiu"))
            .andExpect(status().isOk());
        despesaGestor(v5, "OUTROS", "50.00", null, hoje, "Taxa de agendamento já paga");

        String v3 = criar(ana, cam, "7000.00");
        transicao(v3, "iniciar", 101_500, hoje);
        despesaGestor(v3, "PEDAGIO", "20.00", null, hoje);
        criar(beto, cam, "2000.00");

        JsonNode p = painel("caminhaoId=" + cam);

        // Resultado: só V1 e V2 (concluídas). 15.000 − 3.645,50 = 11.354,50; margem 75,6966…% → 75,70.
        JsonNode r = p.get("resultado");
        assertThat(r.get("viagens").asInt()).isEqualTo(2);
        assertThat(r.get("frete").asString()).isEqualTo("15000.00");
        assertThat(r.get("despesas").asString()).isEqualTo("3645.50");
        assertThat(r.get("lucro").asString()).isEqualTo("11354.50");
        assertThat(r.get("margemPercentual").asString()).isEqualTo("75.70");
        assertThat(r.get("km").asLong()).isEqualTo(1500);
        assertThat(r.get("fretePorKm").asString()).isEqualTo("10.00");
        assertThat(r.get("custoPorKm").asString()).isEqualTo("2.43");           // 2,4303…
        // Consumo só com a viagem que tem litros (V1): 1.000 km ÷ 400 L. Com os 500 km da V2 daria 3,75: errado.
        assertThat(r.get("consumoKmPorLitro").asString()).isEqualTo("2.50");

        // Caixa: pela data de cada lançamento, de qualquer viagem (inclusive a cancelada e a em andamento).
        assertThat(p.get("caixa").get("recebimentos").asString()).isEqualTo("6000.00");
        assertThat(p.get("caixa").get("despesasPagas").asString()).isEqualTo("3715.50");   // 3.600 + 45,50 + 20 + 50
        assertThat(p.get("caixa").get("saldo").asString()).isEqualTo("2284.50");
        // A receber: V1 4.000 + V2 5.000 + V3 7.000 + V4 2.000 (a cancelada não deve nada).
        assertThat(p.get("aReceberGeral").asString()).isEqualTo("18000.00");
        assertThat(p.get("emAndamento").get("viagens").asInt()).isEqualTo(1);
        assertThat(p.get("emAndamento").get("frete").asString()).isEqualTo("7000.00");
        assertThat(p.get("planejadas").get("viagens").asInt()).isEqualTo(1);

        // Mensal: um mês por linha, inclusive vazio; somado, bate com o resultado.
        JsonNode mensal = p.get("mensal");
        assertThat(mensal).hasSize(2);
        assertThat(texto(mensal.get(0), "mes", "frete", "despesas", "lucro"))
            .isEqualTo(List.of(mesPassado.toString().substring(0, 7), "10000.00", "3600.00", "6400.00"));
        assertThat(texto(mensal.get(1), "frete", "despesas", "lucro")).isEqualTo(List.of("5000.00", "45.50", "4954.50"));

        // Categorias: só despesas das concluídas, sem a cancelada.
        assertThat(pares(p.get("porCategoria"), "categoria", "total"))
            .containsExactly("COMBUSTIVEL=3000.00", "PEDAGIO=600.00", "ALIMENTACAO=45.50");

        // Por motorista: maior lucro primeiro.
        assertThat(p.get("porMotorista").get(0).get("nome").asString()).isEqualTo("Ana Painel");
        assertThat(p.get("porMotorista").get(0).get("resultado").get("lucro").asString()).isEqualTo("6400.00");
        assertThat(p.get("porMotorista").get(1).get("resultado").get("consumoKmPorLitro").isNull()).isTrue();
        assertThat(p.get("porCaminhao")).hasSize(1);
        assertThat(p.get("porCaminhao").get(0).get("resultado").get("lucro").asString()).isEqualTo("11354.50");

        // Lista de viagens: mais recente primeiro.
        assertThat(p.get("viagens").get(0).get("id").asString()).isEqualTo(v2);
        assertThat(p.get("viagens").get(1).get("recebido").asString()).isEqualTo("6000.00");

        // Filtro por motorista: só o que é do Beto.
        JsonNode soBeto = painel("caminhaoId=" + cam + "&motoristaId=" + beto.usuarioId());
        assertThat(soBeto.get("resultado").get("frete").asString()).isEqualTo("5000.00");
        assertThat(soBeto.get("aReceberGeral").asString()).isEqualTo("7000.00");     // V2 5.000 + V4 2.000

        // Excel: os MESMOS números, em número de verdade (somável) e com as abas esperadas.
        byte[] xlsx = api.getCom(c.gestor(), "/api/gestor/painel/planilha?de=" + mesPassado + "&ate=" + hoje
                + "&caminhaoId=" + cam)
            .andExpect(status().isOk())
            .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString(".xlsx")))
            .andReturn().getResponse().getContentAsByteArray();
        try (var wb = new XSSFWorkbook(new ByteArrayInputStream(xlsx))) {
            List<String> abas = new ArrayList<>();
            wb.forEach(s -> abas.add(s.getSheetName()));
            assertThat(abas).containsExactly("Resumo", "Mensal", "Despesas por categoria", "Por caminhão",
                "Por motorista", "Viagens");
            Sheet resumo = wb.getSheet("Resumo");
            assertThat(resumo.getRow(3).getCell(0).getStringCellValue()).isEqualTo("Frete total");
            assertThat(resumo.getRow(3).getCell(1).getNumericCellValue()).isEqualTo(15000.00);
            assertThat(resumo.getRow(5).getCell(1).getNumericCellValue()).isEqualTo(11354.50);
            assertThat(wb.getSheet("Viagens").getLastRowNum()).isEqualTo(2);
        }
    }

    /** Sem dados: zeros onde é soma, vazio onde é divisão (nunca "divisão por zero" nem um número inventado). */
    @Test
    void periodoSemViagensNaoInventaIndicadores() throws Exception {
        String cam = c.caminhao(5_000).get("id").asString();
        JsonNode r = painel("caminhaoId=" + cam).get("resultado");
        assertThat(r.get("viagens").asInt()).isZero();
        assertThat(r.get("frete").asString()).isEqualTo("0.00");
        for (String campo : List.of("margemPercentual", "fretePorKm", "custoPorKm", "consumoKmPorLitro")) {
            assertThat(r.get(campo).isNull()).as(campo).isTrue();
        }
    }

    /**
     * Correção da 10.5: viagem concluída hoje com uma chegada informada no futuro (era a previsão) conta no dia em
     * que foi finalizada. Viagens assim existem em produção, de antes da regra que barra data futura; aqui a data é
     * posta direto no banco porque a API já não a aceita.
     */
    @Test
    void concluidaComChegadaFuturaContaNoDiaDaFinalizacao() throws Exception {
        var ana = c.motorista("Ana Previsão");
        String cam = c.caminhao(200_000).get("id").asString();
        String v = criar(ana, cam, "3000.00");
        transicao(v, "iniciar", 200_000, hoje);
        transicao(v, "finalizar", 200_400, hoje);
        jdbc.sql("UPDATE viagens SET data_chegada = :d WHERE id = :id")
            .param("d", hoje.plusDays(8)).param("id", UUID.fromString(v)).update();

        JsonNode p = painel("caminhaoId=" + cam);
        assertThat(p.get("resultado").get("viagens").asInt()).isEqualTo(1);
        assertThat(p.get("resultado").get("frete").asString()).isEqualTo("3000.00");
        assertThat(p.get("viagens").get(0).get("dataChegada").asString()).isEqualTo(hoje.toString());
    }

    /**
     * 10.6: planilha de UMA viagem, para o gestor. Frete 10.000,00; combustível 3.000,00 com 400 L; pedágio
     * 600,00; uma despesa cancelada de 999,99 (aparece marcada, fora do total); recebido 6.000,00 e um estorno.
     * 1.000 km. Lucro 6.400,00, margem 64,00%, a receber 4.000,00, consumo 2,50 km/L.
     */
    @Test
    void planilhaDaViagemConfereComAFicha() throws Exception {
        var ana = c.motorista("Ana Planilha");
        String cam = c.caminhao(300_000).get("id").asString();
        String v = criar(ana, cam, "10000.00");
        transicao(v, "iniciar", 300_000, mesPassado);
        despesaGestor(v, "COMBUSTIVEL", "3000.00", "400.000", mesPassado);
        despesaGestor(v, "PEDAGIO", "600.00", null, mesPassado);
        String errada = despesaGestor(v, "OUTROS", "999.99", null, mesPassado);
        api.postCom(c.gestor(), "/api/gestor/despesas/" + errada + "/cancelar", Map.of("motivo", "Lançada duas vezes"))
            .andExpect(status().isOk());
        transicao(v, "finalizar", 301_000, mesPassado.plusDays(2));
        recebimento(v, "6000.00");
        String estorno = recebimento(v, "100.00");
        api.postCom(c.gestor(), "/api/gestor/recebimentos/" + estorno + "/estornar", Map.of("motivo", "Valor errado"))
            .andExpect(status().isOk());

        byte[] xlsx = api.getCom(c.gestor(), "/api/gestor/viagens/" + v + "/planilha")
            .andExpect(status().isOk())
            .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString(".xlsx")))
            .andReturn().getResponse().getContentAsByteArray();
        try (var wb = new XSSFWorkbook(new ByteArrayInputStream(xlsx))) {
            List<String> abas = new ArrayList<>();
            wb.forEach(s -> abas.add(s.getSheetName()));
            assertThat(abas).containsExactly("Viagem", "Despesas", "Recebimentos");
            Map<String, Object> viagem = rotulos(wb.getSheet("Viagem"));
            assertThat(viagem).containsEntry("Motorista", "Ana Planilha").containsEntry("Frete", 10000.00)
                .containsEntry("Despesas", 3600.00).containsEntry("Lucro", 6400.00).containsEntry("Margem (%)", 64.00)
                .containsEntry("Recebido", 6000.00).containsEntry("A receber", 4000.00)
                .containsEntry("KM rodados", 1000.0).containsEntry("Consumo (km/L)", 2.50);
            Sheet despesas = wb.getSheet("Despesas");
            assertThat(despesas.getLastRowNum()).isEqualTo(3);                      // cabeçalho + 3 despesas
            assertThat(despesas.getRow(3).getCell(6).getStringCellValue()).contains("Lançada duas vezes");
            assertThat(wb.getSheet("Recebimentos").getLastRowNum()).isEqualTo(2);
        }

        // Só o gestor; viagem inexistente é 404.
        api.getCom(ana.tokenAcesso(), "/api/gestor/viagens/" + v + "/planilha").andExpect(status().isForbidden());
        api.getCom(c.gestor(), "/api/gestor/viagens/" + UUID.randomUUID() + "/planilha").andExpect(status().isNotFound());
    }

    /** Rótulo da coluna A → valor da coluna B (texto ou número). */
    static Map<String, Object> rotulos(Sheet s) {
        Map<String, Object> m = new HashMap<>();
        s.forEach(r -> {
            if (r.getCell(0) == null || r.getCell(1) == null) {
                return;
            }
            var c = r.getCell(1);
            m.put(r.getCell(0).getStringCellValue(), switch (c.getCellType()) {
                case NUMERIC -> c.getNumericCellValue();
                default -> c.getStringCellValue();
            });
        });
        return m;
    }

    @Test
    void soOGestorVeOPainelEOPeriodoEConferido() throws Exception {
        var m = c.motorista("Curioso");
        api.getCom(m.tokenAcesso(), "/api/gestor/painel?de=" + hoje + "&ate=" + hoje).andExpect(status().isForbidden());
        api.getCom(m.tokenAcesso(), "/api/gestor/painel/planilha?de=" + hoje + "&ate=" + hoje)
            .andExpect(status().isForbidden());
        assertThat(codigo("/api/gestor/painel?de=" + hoje + "&ate=" + hoje.minusDays(1))).isEqualTo("PERIODO_INVERTIDO");
        assertThat(codigo("/api/gestor/painel?ate=" + hoje)).isEqualTo("PERIODO_OBRIGATORIO");
        assertThat(codigo("/api/gestor/painel?de=2000-01-01&ate=" + hoje)).isEqualTo("PERIODO_LONGO");
    }

    // ---------------------------------------------------------------- apoio

    JsonNode painel(String filtros) throws Exception {
        return api.ler(api.getCom(c.gestor(), "/api/gestor/painel?de=" + mesPassado + "&ate=" + hoje + "&" + filtros)
            .andExpect(status().isOk()));
    }

    String codigo(String url) throws Exception {
        return api.ler(api.getCom(c.gestor(), url).andExpect(status().isBadRequest())).get("codigo").asString();
    }

    String criar(ClienteApi.Sessao motorista, String caminhao, String frete) throws Exception {
        return api.ler(api.postCom(c.gestor(), "/api/gestor/viagens", Cenario.dadosViagem(motorista.usuarioId(),
            caminhao, frete)).andExpect(status().isCreated())).get("viagem").get("id").asString();
    }

    void transicao(String viagem, String acao, int km, LocalDate data) throws Exception {
        api.postCom(c.gestor(), "/api/gestor/viagens/" + viagem + "/" + acao, Map.of("km", km, "data", data.toString(),
            "justificativa", "Lançado pelo escritório")).andExpect(status().isOk());
    }

    String despesaGestor(String viagem, String categoria, String valor, String litros, LocalDate data) throws Exception {
        return despesaGestor(viagem, categoria, valor, litros, data, null);
    }

    String despesaGestor(String viagem, String categoria, String valor, String litros, LocalDate data,
                         String justificativa) throws Exception {
        Map<String, Object> corpo = new HashMap<>(Map.of("categoria", categoria, "valor", valor, "data", data.toString()));
        if (litros != null) {
            corpo.put("litros", litros);
        }
        if (justificativa != null) {
            corpo.put("justificativa", justificativa);
        }
        return api.ler(api.postCom(c.gestor(), "/api/gestor/viagens/" + viagem + "/despesas", corpo)
            .andExpect(status().isCreated())).get("despesa").get("id").asString();
    }

    String recebimento(String viagem, String valor) throws Exception {
        return api.ler(api.postCom(c.gestor(), "/api/gestor/viagens/" + viagem + "/recebimentos",
            Map.of("valor", valor, "data", hoje.toString(), "forma", "PIX")).andExpect(status().isCreated()))
            .get("id").asString();
    }

    static List<String> texto(JsonNode n, String... campos) {
        List<String> r = new ArrayList<>();
        for (String c : campos) {
            r.add(n.get(c).asString());
        }
        return r;
    }

    static List<String> pares(JsonNode lista, String chave, String valor) {
        List<String> r = new ArrayList<>();
        lista.forEach(n -> r.add(n.get(chave).asString() + "=" + n.get(valor).asString()));
        return r;
    }
}
