package br.com.gestaofrota.usuarios.dominio;

import br.com.gestaofrota.compartilhado.dominio.ErroAplicacao;
import java.nio.charset.StandardCharsets;

/**
 * Regra U7: mínimo de 8 caracteres e máximo de 72 <b>bytes</b>. O BCrypt ignora tudo depois do 72º byte; sem este
 * limite, "senha-muito-longa...A" e "senha-muito-longa...B" seriam a mesma senha sem ninguém perceber. Acentos ocupam
 * 2 bytes em UTF-8, por isso o limite é em bytes e não em caracteres.
 */
public final class PoliticaDeSenha {

    public static final int MINIMO_CARACTERES = 8;
    public static final int MAXIMO_BYTES = 72;

    private PoliticaDeSenha() {
    }

    public static void validar(String senha) {
        if (senha == null || senha.codePointCount(0, senha.length()) < MINIMO_CARACTERES) {
            throw ErroAplicacao.dadosInvalidos("SENHA_FRACA",
                "A senha precisa ter pelo menos " + MINIMO_CARACTERES + " caracteres.");
        }
        if (senha.getBytes(StandardCharsets.UTF_8).length > MAXIMO_BYTES) {
            throw ErroAplicacao.dadosInvalidos("SENHA_LONGA_DEMAIS",
                "A senha é longa demais (máximo de " + MAXIMO_BYTES + " bytes; letras acentuadas contam 2).");
        }
    }
}
