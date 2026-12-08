package br.com.gestaofrota.compartilhado.infraestrutura;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Relógio do servidor (§7: datas de auditoria pelo relógio do servidor). Injetado em vez de chamar
 * {@code Instant.now()} direto, para que os testes possam controlar o tempo (ex.: expiração de tokens).
 */
@Configuration
class RelogioConfig {

    @Bean
    Clock relogio() {
        return Clock.systemUTC();
    }
}
