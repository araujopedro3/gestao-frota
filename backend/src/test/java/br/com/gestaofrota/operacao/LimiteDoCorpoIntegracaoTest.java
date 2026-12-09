package br.com.gestaofrota.operacao;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.gestaofrota.PostgresTeste;
import br.com.gestaofrota.RelogioDeTeste;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** Fase 9: corpo grande demais é recusado com 413 antes de o JSON ser lido (SINCRONIZACAO.md §3). */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresTeste.class, RelogioDeTeste.Config.class})
@TestPropertySource(properties = "teste.banco=operacao")
class LimiteDoCorpoIntegracaoTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;

    private String jsonDe(int bytes) {
        return "{\"operacoes\":[],\"x\":\"" + "a".repeat(bytes) + "\"}";
    }

    @Test
    void loteDeSincronizacaoAcimaDe256KbERecusado() throws Exception {
        String gestor = new Cenario(mvc, jdbc).gestor();
        mvc.perform(post("/api/sync/push").header("Authorization", "Bearer " + gestor)
                .contentType(MediaType.APPLICATION_JSON).content(jsonDe(257 * 1024)))
            .andExpect(status().isPayloadTooLarge())
            .andExpect(jsonPath("$.codigo").value("CORPO_GRANDE"));
    }

    @Test
    void loteDe200KbAindaPassaPeloLimite() throws Exception {
        String gestor = new Cenario(mvc, jdbc).gestor();
        // Passa pelo filtro; a resposta é a da sincronização (lista vazia de operações), não 413.
        mvc.perform(post("/api/sync/push").header("Authorization", "Bearer " + gestor)
                .contentType(MediaType.APPLICATION_JSON).content(jsonDe(200 * 1024)))
            .andExpect(status().is2xxSuccessful());
    }

    @Test
    void outrasRotasAceitamAte64Kb() throws Exception {
        String gestor = new Cenario(mvc, jdbc).gestor();
        mvc.perform(post("/api/gestor/viagens").header("Authorization", "Bearer " + gestor)
                .contentType(MediaType.APPLICATION_JSON).content(jsonDe(65 * 1024)))
            .andExpect(status().isPayloadTooLarge());
    }
}
