package br.com.gestaofrota.usuarios.aplicacao;

import java.util.Locale;

/**
 * Códigos para pessoas digitarem (D-007), no alfabeto Base32 de Crockford: sem I, L, O e U, que se confundem com
 * 1, 1, 0 e V. Na leitura, "O" vira "0" e "I"/"L" viram "1", e hífens e espaços são ignorados.
 *
 * <p>Tamanhos: código de redefinição com 12 caracteres (60 bits, vale 24 h); código de emergência com 16 caracteres
 * (80 bits, não expira). Os dois são de uso único e passam pelo limite de tentativas.
 */
public final class CodigosLegiveis {

    private static final char[] ALFABETO = "0123456789ABCDEFGHJKMNPQRSTVWXYZ".toCharArray();

    private CodigosLegiveis() {
    }

    public static String gerar(int caracteres) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < caracteres; i++) {
            if (i > 0 && i % 4 == 0) {
                sb.append('-');
            }
            sb.append(ALFABETO[Tokens.aleatorio().nextInt(ALFABETO.length)]);
        }
        return sb.toString();
    }

    public static String normalizar(String digitado) {
        if (digitado == null) {
            return "";
        }
        return digitado.toUpperCase(Locale.ROOT)
            .replaceAll("[\\s-]", "")
            .replace('O', '0')
            .replace('I', '1')
            .replace('L', '1');
    }
}
