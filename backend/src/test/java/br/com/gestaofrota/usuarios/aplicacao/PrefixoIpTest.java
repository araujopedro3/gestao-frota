package br.com.gestaofrota.usuarios.aplicacao;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class PrefixoIpTest {

    @Test
    void ipv4FicaInteiro() {
        assertThat(LimiteDeTentativas.prefixoIp("189.10.20.30")).isEqualTo("189.10.20.30");
    }

    @Test
    void ipv6EhAgrupadoPeloPrefixo64() {
        // Dois endereços do mesmo /64 (o mesmo aparelho trocando de endereço) contam juntos.
        String a = LimiteDeTentativas.prefixoIp("2804:14c:5b80:8a1a:1111:2222:3333:4444");
        String b = LimiteDeTentativas.prefixoIp("2804:14c:5b80:8a1a:aaaa:bbbb:cccc:dddd");
        assertThat(a).isEqualTo(b).isEqualTo("2804:014c:5b80:8a1a::/64");
    }

    @Test
    void textoQueNaoEhIpNaoDisparaConsultaDns() {
        assertThat(LimiteDeTentativas.prefixoIp("exemplo.com")).isEqualTo("exemplo.com");
        assertThat(LimiteDeTentativas.prefixoIp(null)).isEqualTo("desconhecido");
    }
}
