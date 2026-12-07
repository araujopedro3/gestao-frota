package br.com.gestaofrota.poc;

import java.lang.management.ManagementFactory;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;

/** POC DESCARTÁVEL da Fase 1: mede inicialização, memória e conexão com o PostgreSQL (Neon). */
@SpringBootApplication
public class PocApplication {

    private static final Logger log = LoggerFactory.getLogger(PocApplication.class);

    /** Tempo, em ms, desde o início da JVM até a aplicação ficar pronta para atender. */
    static volatile long inicializacaoMs = -1;
    static volatile Instant prontaEm;

    public static void main(String[] args) {
        SpringApplication.run(PocApplication.class, args);
    }

    @EventListener(ApplicationReadyEvent.class)
    void pronta() {
        inicializacaoMs = ManagementFactory.getRuntimeMXBean().getUptime();
        prontaEm = Instant.now();
        log.info("POC_PRONTA inicializacao_ms={} memoria={}", inicializacaoMs, Memoria.resumo());
    }
}
