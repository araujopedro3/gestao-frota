package br.com.gestaofrota.backup.ferramenta;

import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Criptografia autenticada AES-256-GCM em blocos (construção STREAM, Hoang-Reyhanitabar-Rogaway-Vizár), trazida do
 * Sistema-Loja: cada bloco de 1 MiB tem nonce = prefixo aleatório || contador || marcador de último bloco, e o
 * cabeçalho entra como dado autenticado. Detecta alteração, troca de ordem, remoção e truncamento, sem carregar o
 * arquivo inteiro na memória.
 *
 * <p>Formato: "FRBK" | versão (1) | identificador da chave (8) | prefixo do nonce (7) | blocos (cifrado + tag de 16).
 */
public final class Cripto {

    static final int TAMANHO_SEGMENTO = 1 << 20;
    static final int TAMANHO_CABECALHO = 4 + 1 + 8 + 7;
    static final byte[] MAGICO = {'F', 'R', 'B', 'K'};
    private static final byte VERSAO = 1;
    private static final int TAG = 16;

    private Cripto() {
    }

    public static long tamanhoCifrado(long tamanhoOriginal) {
        long blocos = Math.max(1, (tamanhoOriginal + TAMANHO_SEGMENTO - 1) / TAMANHO_SEGMENTO);
        return TAMANHO_CABECALHO + tamanhoOriginal + blocos * TAG;
    }

    public static void cifrar(Chave chave, InputStream entrada, OutputStream saida) throws IOException {
        byte[] prefixo = new byte[7];
        new SecureRandom().nextBytes(prefixo);
        byte[] cabecalho = ByteBuffer.allocate(TAMANHO_CABECALHO).put(MAGICO).put(VERSAO)
            .put(chave.identificadorBytes()).put(prefixo).array();
        saida.write(cabecalho);
        byte[] atual = entrada.readNBytes(TAMANHO_SEGMENTO);
        int contador = 0;
        while (true) {
            byte[] proximo = atual.length == TAMANHO_SEGMENTO ? entrada.readNBytes(TAMANHO_SEGMENTO) : null;
            boolean ultimo = proximo == null || proximo.length == 0;
            saida.write(processar(Cipher.ENCRYPT_MODE, chave, cabecalho, prefixo, contador++, ultimo, atual));
            if (ultimo) {
                break;
            }
            atual = proximo;
        }
    }

    public static void decifrar(Chave chave, InputStream entrada, OutputStream saida) throws IOException {
        byte[] cabecalho = new byte[TAMANHO_CABECALHO];
        try {
            new DataInputStream(entrada).readFully(cabecalho);
        } catch (EOFException e) {
            throw new BackupException("Arquivo de backup incompleto (cabeçalho ausente).");
        }
        if (!Arrays.equals(Arrays.copyOf(cabecalho, 4), MAGICO) || cabecalho[4] != VERSAO) {
            throw new BackupException("O arquivo não é um backup cifrado deste sistema ou foi alterado.");
        }
        if (!MessageDigest.isEqual(Arrays.copyOfRange(cabecalho, 5, 13), chave.identificadorBytes())) {
            throw new BackupException("Este backup foi cifrado com outra chave. Use a chave correspondente.");
        }
        byte[] prefixo = Arrays.copyOfRange(cabecalho, 13, 20);
        byte[] atual = entrada.readNBytes(TAMANHO_SEGMENTO + TAG);
        int contador = 0;
        while (true) {
            if (atual.length < TAG) {
                throw new BackupException("Arquivo de backup incompleto ou alterado.");
            }
            byte[] proximo = atual.length == TAMANHO_SEGMENTO + TAG
                ? entrada.readNBytes(TAMANHO_SEGMENTO + TAG) : new byte[0];
            boolean ultimo = proximo.length == 0;
            saida.write(processar(Cipher.DECRYPT_MODE, chave, cabecalho, prefixo, contador++, ultimo, atual));
            if (ultimo) {
                break;
            }
            atual = proximo;
        }
    }

    public static void cifrarArquivo(Chave chave, Path origem, Path destino) throws IOException {
        try (var e = Files.newInputStream(origem); var s = Files.newOutputStream(destino)) {
            cifrar(chave, e, s);
        }
    }

    public static void decifrarArquivo(Chave chave, Path origem, Path destino) throws IOException {
        try (var e = Files.newInputStream(origem); var s = Files.newOutputStream(destino)) {
            decifrar(chave, e, s);
        } catch (BackupException e) {
            Files.deleteIfExists(destino);
            throw e;
        }
    }

    private static byte[] processar(int modo, Chave chave, byte[] cabecalho, byte[] prefixo, int contador,
                                    boolean ultimo, byte[] dados) {
        if (contador == Integer.MAX_VALUE) {
            throw new BackupException("Arquivo grande demais para o formato de backup.");
        }
        byte[] nonce = ByteBuffer.allocate(12).put(prefixo).putInt(contador).put((byte) (ultimo ? 1 : 0)).array();
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(modo, chave.chaveAes(), new GCMParameterSpec(TAG * 8, nonce));
            c.updateAAD(cabecalho);
            return c.doFinal(dados);
        } catch (AEADBadTagException e) {
            throw new BackupException("Falha na verificação do backup: arquivo alterado, incompleto ou chave incorreta.");
        } catch (GeneralSecurityException e) {
            throw new BackupException("Falha de criptografia: " + e.getClass().getSimpleName(), e);
        }
    }
}
