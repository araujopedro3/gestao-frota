package br.com.gestaofrota;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

/** Testes do esqueleto: a aplicação sobe com PostgreSQL real e a segurança provisória nega a API. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTeste.class)
class FrotaApplicationTest {

    @Autowired MockMvc mvc;
    @Autowired Flyway flyway;

    @Test
    void sobeComPostgresRealEFlyway() {
        assertThat(flyway.info()).isNotNull();
    }

    @Test
    void saudeEhPublica() throws Exception {
        mvc.perform(get("/api/saude")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void restoDaApiEhNegadoAteExistirAutenticacao() throws Exception {
        mvc.perform(get("/api/viagens")).andExpect(status().isForbidden());
    }
}
