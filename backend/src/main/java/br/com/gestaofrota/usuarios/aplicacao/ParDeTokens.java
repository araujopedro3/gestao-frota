package br.com.gestaofrota.usuarios.aplicacao;

import java.time.Instant;

/** Par de tokens entregue ao aplicativo. O texto dos tokens só existe aqui e na resposta HTTP; o banco guarda o hash. */
public record ParDeTokens(String acesso, Instant acessoExpiraEm, String renovacao, Instant renovacaoExpiraEm) {
}
