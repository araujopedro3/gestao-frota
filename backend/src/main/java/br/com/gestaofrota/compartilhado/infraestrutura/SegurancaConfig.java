package br.com.gestaofrota.compartilhado.infraestrutura;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Configuração PROVISÓRIA (esqueleto): libera apenas a verificação de vida e os arquivos estáticos do PWA,
 * e NEGA todo o resto da API. A autenticação real (papéis GESTOR/MOTORISTA, tokens, CSRF conforme o modelo
 * escolhido) será definida na Fase 2 e implementada na Fase 3.
 */
@Configuration
class SegurancaConfig {

    @Bean
    SecurityFilterChain cadeia(HttpSecurity http) throws Exception {
        return http
            .authorizeHttpRequests(a -> a
                .requestMatchers(HttpMethod.GET, "/api/saude").permitAll()
                .requestMatchers("/api/**").denyAll()
                .requestMatchers(HttpMethod.GET, "/**").permitAll() // front-end compilado e PWA
                .anyRequest().denyAll())
            .csrf(AbstractHttpConfigurer::disable) // provisório: não há rota de escrita liberada
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .formLogin(AbstractHttpConfigurer::disable)
            .httpBasic(AbstractHttpConfigurer::disable)
            .build();
    }
}
