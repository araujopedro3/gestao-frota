package br.com.gestaofrota.usuarios.infraestrutura;

import br.com.gestaofrota.usuarios.aplicacao.Autenticacao;
import br.com.gestaofrota.usuarios.aplicacao.UsuarioAutenticado;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Lê {@code Authorization: Bearer <token>} e, se a sessão for válida, coloca o {@link UsuarioAutenticado} no contexto
 * de segurança com o papel como {@code ROLE_GESTOR} ou {@code ROLE_MOTORISTA}. Sem token ou com token inválido a
 * requisição segue anônima, e as regras de {@link SegurancaConfig} respondem 401 onde for preciso.
 */
class TokenAcessoFiltro extends OncePerRequestFilter {

    private static final String PREFIXO = "Bearer ";

    private final Autenticacao autenticacao;

    TokenAcessoFiltro(Autenticacao autenticacao) {
        this.autenticacao = autenticacao;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest requisicao) {
        return !requisicao.getRequestURI().startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest requisicao, HttpServletResponse resposta, FilterChain cadeia)
        throws ServletException, IOException {
        String cabecalho = requisicao.getHeader(HttpHeaders.AUTHORIZATION);
        if (cabecalho != null && cabecalho.startsWith(PREFIXO)) {
            autenticacao.autenticar(cabecalho.substring(PREFIXO.length()).strip()).ifPresent(this::autenticarContexto);
        }
        try {
            cadeia.doFilter(requisicao, resposta);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private void autenticarContexto(UsuarioAutenticado usuario) {
        var autenticado = UsernamePasswordAuthenticationToken.authenticated(usuario, null,
            List.of(new SimpleGrantedAuthority("ROLE_" + usuario.papel().name())));
        var contexto = SecurityContextHolder.createEmptyContext();
        contexto.setAuthentication(autenticado);
        SecurityContextHolder.setContext(contexto);
    }
}
