package br.com.gestaofrota.backup.ferramenta;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Trazido do Sistema-Loja: a criptografia é a mesma, só muda o cabeçalho ("FRBK") e o prefixo da chave. */
class CriptoTest {

    private static final int SEG = Cripto.TAMANHO_SEGMENTO;
    private final Chave chave = Chave.gerar();

    private static byte[] aleatorio(int n) {
        byte[] b = new byte[n];
        new Random(n).nextBytes(b);
        return b;
    }

    private byte[] cifrar(Chave k, byte[] dados) throws IOException {
        var saida = new ByteArrayOutputStream();
        Cripto.cifrar(k, new ByteArrayInputStream(dados), saida);
        return saida.toByteArray();
    }

    private byte[] decifrar(Chave k, byte[] dados) throws IOException {
        var saida = new ByteArrayOutputStream();
        Cripto.decifrar(k, new ByteArrayInputStream(dados), saida);
        return saida.toByteArray();
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 1000, SEG - 1, SEG, SEG + 1, 3 * SEG + 7})
    void cifraEDecifraQualquerTamanho(int tamanho) throws IOException {
        byte[] original = aleatorio(tamanho);
        byte[] cifrado = cifrar(chave, original);
        assertThat(cifrado).hasSize((int) Cripto.tamanhoCifrado(tamanho));
        assertThat(decifrar(chave, cifrado)).isEqualTo(original);
    }

    @Test
    void textoCifradoNaoContemOTextoOriginalEMudaACadaVez() throws IOException {
        byte[] original = "CPF 529.982.247-25 Maria".repeat(100).getBytes();
        byte[] a = cifrar(chave, original);
        assertThat(new String(a, java.nio.charset.StandardCharsets.ISO_8859_1)).doesNotContain("529.982");
        assertThat(a).isNotEqualTo(cifrar(chave, original));
    }

    @Test
    void recusaQualquerByteAlterado() throws IOException {
        byte[] cifrado = cifrar(chave, aleatorio(2 * SEG + 10));
        for (int pos : new int[] {0, 5, Cripto.TAMANHO_CABECALHO + 3, SEG + 100, cifrado.length - 1}) {
            byte[] adulterado = cifrado.clone();
            adulterado[pos] ^= 1;
            assertThatThrownBy(() -> decifrar(chave, adulterado)).as("posição %d", pos).isInstanceOf(BackupException.class);
        }
    }

    @Test
    void recusaArquivoTruncadoMesmoNoLimiteDeUmBloco() throws IOException {
        byte[] cifrado = cifrar(chave, aleatorio(3 * SEG));
        int limite = Cripto.TAMANHO_CABECALHO + 2 * (SEG + 16);
        assertThatThrownBy(() -> decifrar(chave, Arrays.copyOf(cifrado, limite))).isInstanceOf(BackupException.class);
        assertThatThrownBy(() -> decifrar(chave, Arrays.copyOf(cifrado, cifrado.length - 1))).isInstanceOf(BackupException.class);
        assertThatThrownBy(() -> decifrar(chave, Arrays.copyOf(cifrado, 10))).isInstanceOf(BackupException.class);
    }

    @Test
    void recusaBlocosTrocadosDeOrdem() throws IOException {
        byte[] cifrado = cifrar(chave, aleatorio(3 * SEG));
        int h = Cripto.TAMANHO_CABECALHO, b = SEG + 16;
        byte[] trocado = cifrado.clone();
        System.arraycopy(cifrado, h, trocado, h + b, b);
        System.arraycopy(cifrado, h + b, trocado, h, b);
        assertThatThrownBy(() -> decifrar(chave, trocado)).isInstanceOf(BackupException.class);
    }

    @Test
    void chaveErradaEIdentificadaPeloCabecalho() throws IOException {
        byte[] cifrado = cifrar(chave, aleatorio(100));
        assertThatThrownBy(() -> decifrar(Chave.gerar(), cifrado)).isInstanceOf(BackupException.class).hasMessageContaining("chave");
    }

    @Test
    void chaveSalvaELidaDoArquivoComFormatoVerificado(@TempDir Path dir) throws IOException {
        Path arq = dir.resolve("chave.txt");
        chave.salvar(arq);
        assertThat(Chave.ler(arq).identificador()).isEqualTo(chave.identificador());
        assertThat(Files.readString(arq)).startsWith("FROTA-BACKUP-CHAVE-v1:");
        assertThatThrownBy(() -> chave.salvar(arq)).as("não sobrescreve chave existente").isInstanceOf(BackupException.class);
        Files.writeString(dir.resolve("ruim.txt"), "FROTA-BACKUP-CHAVE-v1:AAAA");
        assertThatThrownBy(() -> Chave.ler(dir.resolve("ruim.txt"))).isInstanceOf(BackupException.class);
        assertThat(chave.toString()).doesNotContain(Files.readString(arq).substring(22, 41));
    }
}
