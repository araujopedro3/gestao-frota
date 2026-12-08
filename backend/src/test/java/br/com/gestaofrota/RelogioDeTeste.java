package br.com.gestaofrota;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * Relógio que os testes podem adiantar ({@link #avancar}), para verificar expiração de token e tolerância de reuso
 * sem esperar o tempo passar de verdade. Começa na hora real.
 */
public class RelogioDeTeste extends Clock {

    private volatile Duration deslocamento = Duration.ZERO;

    public void avancar(Duration d) {
        deslocamento = deslocamento.plus(d);
    }

    public void zerar() {
        deslocamento = Duration.ZERO;
    }

    @Override
    public Instant instant() {
        return Instant.now().plus(deslocamento);
    }

    @Override
    public ZoneId getZone() {
        return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
        throw new UnsupportedOperationException();
    }

    @TestConfiguration(proxyBeanMethods = false)
    public static class Config {
        @Bean
        @Primary
        RelogioDeTeste relogioDeTeste() {
            return new RelogioDeTeste();
        }
    }
}
