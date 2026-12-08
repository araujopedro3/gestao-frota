package br.com.gestaofrota.compartilhado;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.com.gestaofrota.compartilhado.dominio.Dinheiro;
import br.com.gestaofrota.compartilhado.dominio.ErroAplicacao;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class DinheiroTest {

    @Test
    void leSoOTextoDecimalDaApi() {
        assertThat(Dinheiro.ler("1234.5", "valor")).isEqualTo(new BigDecimal("1234.50"));
        assertThatThrownBy(() -> Dinheiro.ler("1234,50", "valor")).isInstanceOf(ErroAplicacao.class);
        assertThatThrownBy(() -> Dinheiro.ler("1.005", "valor")).isInstanceOf(ErroAplicacao.class);
        assertThatThrownBy(() -> Dinheiro.ler("-1.00", "valor")).isInstanceOf(ErroAplicacao.class);
    }

    @Test
    void exibeNoFormatoBrasileiro() {
        assertThat(Dinheiro.exibir(new BigDecimal("0.5"))).isEqualTo("R$ 0,50");
        assertThat(Dinheiro.exibir(new BigDecimal("999.99"))).isEqualTo("R$ 999,99");
        assertThat(Dinheiro.exibir(new BigDecimal("6000.00"))).isEqualTo("R$ 6.000,00");
        assertThat(Dinheiro.exibir(new BigDecimal("1234567.89"))).isEqualTo("R$ 1.234.567,89");
        assertThat(Dinheiro.exibir(new BigDecimal("-100"))).isEqualTo("-R$ 100,00");
    }
}
