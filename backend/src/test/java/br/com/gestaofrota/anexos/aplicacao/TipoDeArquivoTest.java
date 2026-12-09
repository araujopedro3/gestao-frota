package br.com.gestaofrota.anexos.aplicacao;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class TipoDeArquivoTest {

    private static byte[] b(int... v) {
        byte[] r = new byte[v.length];
        for (int i = 0; i < v.length; i++) {
            r[i] = (byte) v[i];
        }
        return r;
    }

    @Test
    void reconheceSoPeloConteudo() {
        assertThat(TipoDeArquivo.detectar(b(0xFF, 0xD8, 0xFF, 0xE1))).isEqualTo("image/jpeg");
        assertThat(TipoDeArquivo.detectar(b(0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0))).isEqualTo("image/png");
        assertThat(TipoDeArquivo.detectar("RIFF\0\0\0\0WEBPVP8 ".getBytes(StandardCharsets.ISO_8859_1)))
            .isEqualTo("image/webp");
        assertThat(TipoDeArquivo.detectar("%PDF-1.7".getBytes(StandardCharsets.US_ASCII))).isEqualTo("application/pdf");
        assertThat(TipoDeArquivo.detectar("RIFF\0\0\0\0WAVEfmt ".getBytes(StandardCharsets.ISO_8859_1))).isNull();
        assertThat(TipoDeArquivo.detectar("<svg onload=alert(1)>".getBytes(StandardCharsets.UTF_8))).isNull();
        assertThat(TipoDeArquivo.detectar(b(0xFF, 0xD8))).isNull();                 // curto demais
        assertThat(TipoDeArquivo.detectar(new byte[0])).isNull();
    }

    @Test
    void nomeSemPastaNemControle() {
        assertThat(Anexos.limparNome("C:\\Users\\ze\\cupom.jpg", "image/jpeg")).isEqualTo("cupom.jpg");
        assertThat(Anexos.limparNome("../../etc/passwd", "image/jpeg")).isEqualTo("passwd");
        assertThat(Anexos.limparNome("nota\u0000\n\"fiscal\".pdf", "application/pdf")).isEqualTo("notafiscal.pdf");
        assertThat(Anexos.limparNome("  ", "image/png")).isEqualTo("anexo.png");
        assertThat(Anexos.limparNome(null, "application/pdf")).isEqualTo("anexo.pdf");
        assertThat(Anexos.limparNome("a".repeat(300) + ".jpg", "image/jpeg")).hasSize(200).endsWith(".jpg");
    }
}
