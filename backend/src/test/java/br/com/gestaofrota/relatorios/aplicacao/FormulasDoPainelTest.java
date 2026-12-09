package br.com.gestaofrota.relatorios.aplicacao;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.gestaofrota.relatorios.aplicacao.PainelDoGestor.ViagemNoPeriodo;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * As fórmulas do painel com os MESMOS casos do aparelho (D-013/D-038): o arquivo fica no front-end, que já o
 * usa em financas.test.ts. Se o arredondamento de um lado mudar, um dos dois testes quebra.
 */
class FormulasDoPainelTest {

    static final Path CASOS = Path.of("..", "frontend", "src", "servicos", "casos-indicadores.json");

    static Stream<JsonNode> casos() {
        List<JsonNode> l = new ArrayList<>();
        JsonMapper.builder().build().readTree(CASOS.toFile()).get("casos").forEach(l::add);
        return l.stream();
    }

    @ParameterizedTest(name = "{index}")
    @MethodSource("casos")
    void mesmasFormulasDoAparelho(JsonNode c) {
        var r = PainelDoGestor.resultado(List.of(viagem(c.get("frete").asString(), c.get("despesas").asString(),
            c.get("km").isNull() ? null : c.get("km").asInt(),
            c.get("litros").isNull() ? null : c.get("litros").asString())));
        Map<String, String> obtido = new LinkedHashMap<>();
        obtido.put("lucro", texto(r.lucro()));
        obtido.put("margemPercentual", texto(r.margemPercentual()));
        obtido.put("fretePorKm", texto(r.fretePorKm()));
        obtido.put("custoPorKm", texto(r.custoPorKm()));
        obtido.put("consumoKmPorLitro", texto(r.consumoKmPorLitro()));
        Map<String, String> esperado = new LinkedHashMap<>();
        c.get("esperado").properties().forEach(e -> esperado.put(e.getKey(), e.getValue().isNull() ? null
            : e.getValue().asString()));
        assertThat(obtido).as(c.get("nome").asString()).isEqualTo(esperado);
    }

    /** No agregado, o consumo usa só as viagens com litros (km de viagem sem nota de combustível inflaria o km/L). */
    @Test
    void consumoDoGrupoIgnoraViagensSemLitros() {
        var r = PainelDoGestor.resultado(List.of(viagem("1000.00", "0.00", 1000, "400"),
            viagem("1000.00", "0.00", 500, null)));
        assertThat(r.consumoKmPorLitro()).isEqualByComparingTo("2.50");
        assertThat(r.km()).isEqualTo(1500);
        assertThat(r.fretePorKm()).isEqualByComparingTo("1.33");
    }

    static ViagemNoPeriodo viagem(String frete, String despesas, Integer km, String litros) {
        return new ViagemNoPeriodo(UUID.randomUUID(), LocalDate.of(2026, 12, 1), "A", "B", UUID.randomUUID(), "ABC1D23",
            "M", UUID.randomUUID(), "Motorista", new BigDecimal(frete), new BigDecimal(despesas), BigDecimal.ZERO, km,
            litros == null ? null : new BigDecimal(litros));
    }

    static String texto(BigDecimal v) {
        return v == null ? null : v.toPlainString();
    }
}
