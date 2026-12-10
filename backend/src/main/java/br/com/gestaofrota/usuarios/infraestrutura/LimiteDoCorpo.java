package br.com.gestaofrota.usuarios.infraestrutura;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Tamanho máximo do corpo das requisições da API (Fase 9, SINCRONIZACAO.md §3): 256 KB para um lote de
 * sincronização, 6 MB para o envio de anexo (o mesmo teto do multipart: 5 MB por arquivo, D-057) e 64 KB para o
 * resto (o maior formulário do sistema tem poucos KB). Acima disso → 413
 * {@code CORPO_GRANDE}, antes de o JSON ser lido: um envio gigante não ocupa a memória do servidor gratuito.
 *
 * <p>Sem Content-Length (envio "chunked"), o filtro lê no máximo limite + 1 byte para decidir.
 */
@Component
class LimiteDoCorpo extends OncePerRequestFilter {

    static final int LIMITE_SINCRONIZACAO = 256 * 1024;
    static final int LIMITE_ANEXO = 6 * 1024 * 1024;
    static final int LIMITE_PADRAO = 64 * 1024;

    @Override
    protected boolean shouldNotFilter(HttpServletRequest pedido) {
        String m = pedido.getMethod();
        return !pedido.getRequestURI().startsWith("/api/")
            || !(m.equals("POST") || m.equals("PUT") || m.equals("PATCH"));
    }

    static int limitePara(String caminho) {
        return switch (caminho) {
            case "/api/sync/push" -> LIMITE_SINCRONIZACAO;
            case "/api/anexos" -> LIMITE_ANEXO;
            default -> LIMITE_PADRAO;
        };
    }

    @Override
    protected void doFilterInternal(HttpServletRequest pedido, HttpServletResponse resposta, FilterChain cadeia)
        throws ServletException, IOException {
        int limite = limitePara(pedido.getRequestURI());
        long declarado = pedido.getContentLengthLong();
        if (declarado > limite) {
            recusar(resposta, limite);
            return;
        }
        if (declarado >= 0) {
            cadeia.doFilter(pedido, resposta); // o servidor de aplicação não lê além do Content-Length declarado
            return;
        }
        byte[] corpo = pedido.getInputStream().readNBytes(limite + 1);
        if (corpo.length > limite) {
            recusar(resposta, limite);
            return;
        }
        cadeia.doFilter(new CorpoLido(pedido, corpo), resposta);
    }

    private static void recusar(HttpServletResponse resposta, int limite) throws IOException {
        RespostaDeErroJson.escrever(resposta, 413, "Envio grande demais", "CORPO_GRANDE",
            "O envio passou de " + (limite / 1024) + " KB. Envie em partes menores.");
    }

    /** Pedido cujo corpo já foi lido (até o limite) e é entregue de novo ao controller. */
    private static final class CorpoLido extends HttpServletRequestWrapper {

        private final byte[] corpo;

        CorpoLido(HttpServletRequest pedido, byte[] corpo) {
            super(pedido);
            this.corpo = corpo;
        }

        @Override
        public ServletInputStream getInputStream() {
            var entrada = new ByteArrayInputStream(corpo);
            return new ServletInputStream() {
                @Override
                public int read() {
                    return entrada.read();
                }

                @Override
                public int read(byte[] b, int inicio, int tamanho) {
                    return entrada.read(b, inicio, tamanho);
                }

                @Override
                public boolean isFinished() {
                    return entrada.available() == 0;
                }

                @Override
                public boolean isReady() {
                    return true;
                }

                @Override
                public void setReadListener(ReadListener ouvinte) {
                    throw new UnsupportedOperationException();
                }
            };
        }

        @Override
        public BufferedReader getReader() {
            return new BufferedReader(new InputStreamReader(getInputStream(), StandardCharsets.UTF_8));
        }

        @Override
        public int getContentLength() {
            return corpo.length;
        }

        @Override
        public long getContentLengthLong() {
            return corpo.length;
        }
    }
}
