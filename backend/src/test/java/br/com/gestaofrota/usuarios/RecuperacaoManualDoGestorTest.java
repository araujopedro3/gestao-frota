package br.com.gestaofrota.usuarios;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.gestaofrota.PostgresTeste;
import br.com.gestaofrota.RelogioDeTeste;
import br.com.gestaofrota.operacao.Cenario;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Fase 9 (D-007): o script de recuperação manual do único gestor, executado como está no repositório (só as duas
 * marcas trocadas), num PostgreSQL real. O hash que o pgcrypto gera tem de ser aceito pelo BCrypt do Spring.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresTeste.class, RelogioDeTeste.Config.class})
@TestPropertySource(properties = "teste.banco=operacao")
class RecuperacaoManualDoGestorTest {

    private static final Path SCRIPT = Path.of("..", "infra", "recuperacao", "recuperar-gestor.sql");

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired DataSource banco;

    private void rodarScript(String email, String senha) throws Exception {
        String sql = Files.readString(SCRIPT, StandardCharsets.UTF_8)
            .replace("'EMAIL_DO_GESTOR'", "'" + email + "'")
            .replace("text := 'SENHA_TEMPORARIA'", "text := '" + senha + "'");
        try (var conexao = banco.getConnection(); var comando = conexao.createStatement()) {
            comando.execute(sql);
        }
    }

    private ClienteApi.Sessao gestorAtivo(Cenario c, String email) throws Exception {
        var s = c.motorista("Gestora Perdida");
        jdbc.sql("UPDATE usuarios SET papel = 'GESTOR', email = :e WHERE id = :id")
            .param("e", email).param("id", s.usuarioId()).update();
        return s;
    }

    @Test
    void gestorEntraComASenhaTemporariaESessoesAntigasCaem() throws Exception {
        var c = new Cenario(mvc, jdbc);
        String email = "gestora-" + UUID.randomUUID() + "@teste.com";
        var antiga = gestorAtivo(c, email);

        rodarScript(email.toUpperCase(), "temporaria-2026");

        c.api.login(email, ClienteApi.SENHA, UUID.randomUUID(), ClienteApi.ipUnico())
            .andExpect(status().isUnauthorized());
        c.api.entrar(email, "temporaria-2026"); // falha o teste se o login não der certo
        c.api.getCom(antiga.tokenAcesso(), "/api/eu").andExpect(status().isUnauthorized());
        assertThat(jdbc.sql("SELECT count(*) FROM auditoria WHERE entidade_id = :id AND operacao = 'SENHA_REDEFINIDA'")
            .param("id", antiga.usuarioId()).query(Long.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT count(*) FROM pg_extension WHERE extname = 'pgcrypto'").query(Long.class).single())
            .as("o script remove o pgcrypto ao terminar").isZero();
    }

    @Test
    void emailDeMotoristaParaComErroENaoMudaNada() throws Exception {
        var c = new Cenario(mvc, jdbc);
        var motorista = c.motorista("Motorista Comum");
        String email = jdbc.sql("SELECT email FROM usuarios WHERE id = :id").param("id", motorista.usuarioId())
            .query(String.class).single();
        String hashAntes = jdbc.sql("SELECT senha_hash FROM usuarios WHERE id = :id")
            .param("id", motorista.usuarioId()).query(String.class).single();

        assertThatThrownBy(() -> rodarScript(email, "temporaria-2026")).hasMessageContaining("Nenhum gestor ativo");

        assertThat(jdbc.sql("SELECT senha_hash FROM usuarios WHERE id = :id").param("id", motorista.usuarioId())
            .query(String.class).single()).isEqualTo(hashAntes);
    }

    @Test
    void esquecerDeTrocarASenhaParaComErro() {
        assertThatThrownBy(() -> rodarScript("qualquer@teste.com", "SENHA_TEMPORARIA"))
            .hasMessageContaining("Troque SENHA_TEMPORARIA");
    }
}
