package br.com.gestaofrota.backup.ferramenta;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class RetencaoTest {

    private static String nome(String dia) { return "frota_" + dia.replace("-", "") + "_020000.fbk"; }

    @Test
    void mantemOsMaisRecentesEApagaOsDemais() {
        var nomes = IntStream.rangeClosed(1, 10).mapToObj(d -> nome("2026-01-%02d".formatted(d))).toList();
        assertThat(Retencao.excedentes(nomes, 7)).containsExactly(nome("2026-01-01"), nome("2026-01-02"), nome("2026-01-03"));
    }

    @Test
    void nuncaApagaAUltimaCopiaMesmoComLimiteZero() {
        assertThat(Retencao.excedentes(List.of(nome("2026-01-01"), nome("2026-01-02")), 0)).containsExactly(nome("2026-01-01"));
        assertThat(Retencao.excedentes(List.of(nome("2026-01-01")), 0)).isEmpty();
        assertThat(Retencao.excedentes(List.of(), 3)).isEmpty();
    }

    @Test
    void ignoraArquivosForaDoPadraoEIncompletos() {
        var nomes = List.of(nome("2026-01-01"), nome("2026-01-02"), "frota_20260103_020000.fbk.parcial", "anotacoes.txt");
        assertThat(Retencao.excedentes(nomes, 1)).containsExactly(nome("2026-01-01"));
        assertThat(Retencao.incompletos(nomes)).containsExactly("frota_20260103_020000.fbk.parcial");
    }

    @Test
    void semanalNoDomingoOuQuandoODomingoFoiPerdido() {
        LocalDate domingo = LocalDate.of(2026, 11, 29);
        assertThat(Retencao.precisaSemanal(domingo, List.of())).isTrue();
        assertThat(Retencao.precisaSemanal(domingo, List.of(nome("2026-11-29")))).as("já feito hoje").isFalse();
        assertThat(Retencao.precisaSemanal(domingo.plusDays(1), List.of(nome("2026-11-22")))).as("domingo perdido").isTrue();
        assertThat(Retencao.precisaSemanal(domingo.plusDays(1), List.of(nome("2026-11-29")))).isFalse();
        assertThat(Retencao.precisaSemanal(LocalDate.of(2026, 11, 25), List.of(nome("2026-11-22")))).isFalse();
    }

    @Test
    void mensalNoPrimeiroDiaOuNoPrimeiroBackupDoMes() {
        assertThat(Retencao.precisaMensal(LocalDate.of(2026, 12, 1), List.of(nome("2026-11-01")))).isTrue();
        assertThat(Retencao.precisaMensal(LocalDate.of(2026, 12, 3), List.of(nome("2026-11-01")))).as("dia 1 perdido").isTrue();
        assertThat(Retencao.precisaMensal(LocalDate.of(2026, 12, 3), List.of(nome("2026-12-01")))).isFalse();
    }
}
