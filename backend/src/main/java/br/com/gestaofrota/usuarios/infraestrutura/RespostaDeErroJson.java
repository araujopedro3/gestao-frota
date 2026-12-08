package br.com.gestaofrota.usuarios.infraestrutura;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Erros gerados pelos filtros de segurança (antes de chegar a um controller) no mesmo formato Problem Details da API.
 * As mensagens são fixas e sem dados do usuário, então montar o JSON à mão é seguro.
 */
final class RespostaDeErroJson {

    private RespostaDeErroJson() {
    }

    static void escrever(HttpServletResponse resposta, int status, String titulo, String codigo, String mensagem)
        throws IOException {
        resposta.setStatus(status);
        resposta.setContentType("application/problem+json");
        resposta.setCharacterEncoding(StandardCharsets.UTF_8.name());
        resposta.getWriter().write("{\"type\":\"about:blank\",\"title\":\"" + titulo + "\",\"status\":" + status
            + ",\"detail\":\"" + mensagem + "\",\"codigo\":\"" + codigo + "\"}");
    }
}
