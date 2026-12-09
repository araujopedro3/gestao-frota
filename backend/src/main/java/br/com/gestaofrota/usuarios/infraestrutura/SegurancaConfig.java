package br.com.gestaofrota.usuarios.infraestrutura;

import br.com.gestaofrota.usuarios.aplicacao.Autenticacao;
import br.com.gestaofrota.usuarios.aplicacao.ConfiguracaoDeSessao;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.annotation.web.configurers.HeadersConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;

/**
 * Regras de acesso do servidor (docs/SEGURANCA.md §1–§3).
 *
 * <p><b>Por que o CSRF do Spring está desligado:</b> a API autentica pelo cabeçalho {@code Authorization}, que o
 * navegador nunca envia sozinho para outro site; sem cookie de sessão, não há o que um site malicioso explorar. As
 * duas únicas rotas que usam cookie ({@code /api/auth/renovar} e {@code /api/auth/sair}) têm proteção própria:
 * cookie {@code SameSite=Strict}, conferência do {@code Origin} e o cabeçalho {@code X-Frota-Csrf} (ver
 * {@code AutenticacaoController}).
 *
 * <p>Sem CORS: o front-end é servido pelo mesmo endereço do back-end.
 */
@Configuration
@EnableConfigurationProperties(ConfiguracaoDeSessao.class)
class SegurancaConfig {

    static final String CSP = "default-src 'self'; script-src 'self'; style-src 'self'; img-src 'self' data: blob:; "
        + "connect-src 'self'; manifest-src 'self'; worker-src 'self'; frame-ancestors 'none'; base-uri 'self'; "
        + "form-action 'self'";

    @Bean
    SecurityFilterChain cadeia(HttpSecurity http, Autenticacao autenticacao) throws Exception {
        return http
            .authorizeHttpRequests(a -> a
                .requestMatchers(HttpMethod.GET, "/api/saude").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/auth/cadastro", "/api/auth/login", "/api/auth/renovar",
                    "/api/auth/redefinir", "/api/auth/sair").permitAll()
                .requestMatchers("/api/gestor/**").hasRole("GESTOR")
                .requestMatchers("/api/motorista/**").hasRole("MOTORISTA")
                .requestMatchers("/api/**").authenticated()
                .requestMatchers(HttpMethod.GET, "/**").permitAll() // front-end compilado e PWA
                .anyRequest().denyAll())
            .addFilterBefore(new TokenAcessoFiltro(autenticacao), AnonymousAuthenticationFilter.class)
            .exceptionHandling(e -> e
                .authenticationEntryPoint((req, resp, ex) -> RespostaDeErroJson.escrever(resp,
                    HttpServletResponse.SC_UNAUTHORIZED, "Unauthorized", "NAO_AUTENTICADO",
                    "Sua sessão expirou. Entre novamente."))
                .accessDeniedHandler((req, resp, ex) -> RespostaDeErroJson.escrever(resp,
                    HttpServletResponse.SC_FORBIDDEN, "Forbidden", "PERMISSAO_NEGADA",
                    "Você não tem permissão para esta ação.")))
            .csrf(AbstractHttpConfigurer::disable) // ver o comentário da classe
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .formLogin(AbstractHttpConfigurer::disable)
            .httpBasic(AbstractHttpConfigurer::disable)
            .logout(AbstractHttpConfigurer::disable)
            .requestCache(AbstractHttpConfigurer::disable)
            .headers(h -> h
                .contentSecurityPolicy(c -> c.policyDirectives(CSP))
                .referrerPolicy(r -> r.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.NO_REFERRER))
                .permissionsPolicyHeader(p -> p.policy("camera=(), microphone=(), geolocation=(), payment=()"))
                .frameOptions(f -> f.deny())
                // O Cache-Control padrão do Spring (no-cache) atrapalharia o cache dos arquivos do PWA; a API recebe
                // no-store em ApiSemCache.
                .cacheControl(HeadersConfigurer.CacheControlConfig::disable))
            .build();
    }

    /** D-019: BCrypt com custo configurável; o valor usado no Render vem da medição desta fase. */
    @Bean
    PasswordEncoder codificadorDeSenha(@Value("${app.senha.custo-bcrypt:10}") int custo) {
        return new BCryptPasswordEncoder(custo);
    }
}
