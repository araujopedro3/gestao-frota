package br.com.gestaofrota.usuarios.infraestrutura;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** Respostas da API nunca ficam em cache do navegador ou de proxies: contêm dados financeiros e tokens. */
@Component
class ApiSemCache extends OncePerRequestFilter {

    @Override
    protected boolean shouldNotFilter(HttpServletRequest requisicao) {
        return !requisicao.getRequestURI().startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest requisicao, HttpServletResponse resposta, FilterChain cadeia)
        throws ServletException, IOException {
        resposta.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        cadeia.doFilter(requisicao, resposta);
    }
}
