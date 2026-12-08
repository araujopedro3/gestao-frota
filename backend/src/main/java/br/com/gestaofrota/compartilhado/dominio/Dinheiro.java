package br.com.gestaofrota.compartilhado.dominio;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.regex.Pattern;

/**
 * Valores em R$ (regra fixa do projeto): {@code BigDecimal} com 2 casas no Java, {@code NUMERIC(15,2)} no banco e
 * TEXTO decimal no JSON ("1234.50"). Número de ponto flutuante nunca entra: 0,1 + 0,2 em {@code double} dá
 * 0,30000000000000004, e em dinheiro essa diferença vira centavo sumido.
 */
public final class Dinheiro {

    /** Até 13 dígitos inteiros (o limite de NUMERIC(15,2)), ponto como separador e no máximo 2 casas. */
    private static final Pattern FORMATO = Pattern.compile("^\\d{1,13}(\\.\\d{1,2})?$");

    private Dinheiro() {
    }

    /** "1234.5" → 1234.50. Recusa vírgula, sinal, notação científica e mais de 2 casas (não arredonda escondido). */
    public static BigDecimal ler(String texto, String campo) {
        if (texto == null || !FORMATO.matcher(texto.strip()).matches()) {
            throw ErroAplicacao.dadosInvalidos("VALOR_INVALIDO",
                "O campo " + campo + " precisa ser um valor como 1234.50 (ponto e até 2 casas).");
        }
        return new BigDecimal(texto.strip()).setScale(2, RoundingMode.UNNECESSARY);
    }

    public static BigDecimal lerOpcional(String texto, String campo) {
        return texto == null || texto.isBlank() ? null : ler(texto, campo);
    }

    public static String texto(BigDecimal valor) {
        return valor == null ? null : valor.setScale(2, RoundingMode.UNNECESSARY).toPlainString();
    }

    /** Para mensagens ao usuário: "R$ 6.000,00". Sem passar por double; arredonda meio-para-cima. */
    public static String exibir(BigDecimal valor) {
        String t = valor.setScale(2, RoundingMode.HALF_UP).abs().toPlainString();
        String inteiro = t.substring(0, t.length() - 3);
        StringBuilder agrupado = new StringBuilder();
        for (int i = 0; i < inteiro.length(); i++) {
            if (i > 0 && (inteiro.length() - i) % 3 == 0) {
                agrupado.append('.');
            }
            agrupado.append(inteiro.charAt(i));
        }
        return (valor.signum() < 0 ? "-" : "") + "R$ " + agrupado + "," + t.substring(t.length() - 2);
    }
}
