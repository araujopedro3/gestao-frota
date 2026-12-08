package br.com.gestaofrota;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

/** A aplicação sobe com PostgreSQL real; a API exige autenticação, exceto a verificação de vida. */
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
    void restoDaApiExigeAutenticacao() throws Exception {
        mvc.perform(get("/api/eu")).andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.codigo").value("NAO_AUTENTICADO"));
    }
}
