package br.com.gestaofrota;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * PostgreSQL REAL para os testes de integração (Testcontainers). Mesma versão principal do Neon (17).
 * Importe com @Import(PostgresTeste.class). Exige Docker em execução.
 */
@TestConfiguration(proxyBeanMethods = false)
public class PostgresTeste {

    @Bean
    @ServiceConnection
    PostgreSQLContainer<?> postgres() {
        return new PostgreSQLContainer<>(DockerImageName.parse("postgres:17-alpine"));
    }
}
