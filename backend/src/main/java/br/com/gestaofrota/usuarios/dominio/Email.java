package br.com.gestaofrota.usuarios.dominio;

import br.com.gestaofrota.compartilhado.dominio.ErroAplicacao;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Normalização única do e-mail (regra U1): sem espaços nas pontas e em minúsculas, antes de gravar e de buscar.
 * O formato é conferido DEPOIS de normalizar; senão " Ana@X.com " seria recusado por causa dos espaços.
 */
public final class Email {

    /** Conferência simples de propósito: não há envio de e-mail (D-007), só precisa parecer um endereço. */
    private static final Pattern FORMATO = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
    private static final int MAXIMO = 254;

    private Email() {
    }

    public static String normalizar(String email) {
        return email == null ? null : email.strip().toLowerCase(Locale.ROOT);
    }

    public static String normalizarEValidar(String email) {
        String n = normalizar(email);
        if (n == null || n.length() > MAXIMO || !FORMATO.matcher(n).matches()) {
            throw ErroAplicacao.dadosInvalidos("EMAIL_INVALIDO", "Informe um e-mail válido.");
        }
        return n;
    }
}
