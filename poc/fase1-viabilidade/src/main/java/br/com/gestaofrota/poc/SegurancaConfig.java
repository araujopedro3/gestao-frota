package br.com.gestaofrota.poc;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Spring Security presente só para pesar na memória/inicialização como no sistema real.
 * Libera apenas as rotas da POC (sem dados sensíveis); o resto é negado.
 */
@Configuration
class SegurancaConfig {

    @Bean
    SecurityFilterChain cadeia(HttpSecurity http) throws Exception {
        return http
            .authorizeHttpRequests(a -> a
                .requestMatchers(HttpMethod.GET, "/health", "/health/db", "/poc/memoria").permitAll()
                .requestMatchers(HttpMethod.POST, "/poc/registros").permitAll() // protegido por token no controller
                .anyRequest().denyAll())
            // POC sem sessão nem cookies: CSRF não se aplica (não há credencial enviada automaticamente pelo navegador).
            .csrf(AbstractHttpConfigurer::disable)
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .formLogin(AbstractHttpConfigurer::disable)
            .httpBasic(AbstractHttpConfigurer::disable)
            .build();
    }
}
