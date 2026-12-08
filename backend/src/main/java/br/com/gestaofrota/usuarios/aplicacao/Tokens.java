package br.com.gestaofrota.usuarios.aplicacao;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Tokens opacos (D-006): 256 bits aleatórios em base64url. No banco vai só o SHA-256. O SHA-256 basta (sem BCrypt)
 * porque o token já é longo e aleatório: não há como adivinhá-lo por tentativa, ao contrário de uma senha.
 */
public final class Tokens {

    private static final SecureRandom ALEATORIO = new SecureRandom();

    private Tokens() {
    }

    public static String gerar() {
        byte[] bytes = new byte[32];
        ALEATORIO.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public static byte[] hash(String valor) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(valor.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 indisponível na JVM", e);
        }
    }

    /** Comparação em tempo constante: o tempo da resposta não revela quantos bytes coincidiram. */
    public static boolean iguais(byte[] a, byte[] b) {
        return MessageDigest.isEqual(a, b);
    }

    static SecureRandom aleatorio() {
        return ALEATORIO;
    }
}
