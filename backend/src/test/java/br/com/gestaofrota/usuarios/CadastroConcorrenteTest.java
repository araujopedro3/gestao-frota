package br.com.gestaofrota.usuarios;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.gestaofrota.PostgresTeste;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Regra U2 sob concorrência real: 20 cadastros chegam ao mesmo tempo em um banco vazio e exatamente um vira gestor.
 *
 * <p>A propriedade {@code teste.banco} só existe para que este teste tenha um contexto próprio e, com ele, um
 * PostgreSQL novo e vazio (os outros testes já terão criado o primeiro gestor no banco deles).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTeste.class)
@TestPropertySource(properties = "teste.banco=concorrencia")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class CadastroConcorrenteTest {

    private static final int CADASTROS = 20;

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;

    @Test
    @Order(1)
    void vinteCadastrosSimultaneosGeramExatamenteUmGestor() throws Exception {
        ClienteApi api = new ClienteApi(mvc);
        List<String> situacoes = executarJuntos(i -> {
            var r = api.cadastrar("Pessoa " + i, ClienteApi.emailUnico("corrida" + i), ClienteApi.SENHA,
                ClienteApi.ipUnico()).andReturn().getResponse();
            return r.getStatus() + " " + api.lerTexto(r.getContentAsString()).path("situacao").asString("");
        });

        assertThat(situacoes).filteredOn(s -> s.equals("201 GESTOR_ATIVO")).hasSize(1);
        assertThat(situacoes).filteredOn(s -> s.equals("201 AGUARDANDO_APROVACAO")).hasSize(CADASTROS - 1);

        // Conferência direta no banco, sem passar pela aplicação.
        assertThat(jdbc.sql("SELECT count(*) FROM usuarios WHERE papel = 'GESTOR'").query(Long.class).single())
            .isEqualTo(1);
        assertThat(jdbc.sql("SELECT count(*) FROM usuarios WHERE papel = 'MOTORISTA' AND NOT ativo")
            .query(Long.class).single()).isEqualTo(CADASTROS - 1);
        UUID gestorInicial = jdbc.sql("SELECT gestor_inicial_id FROM sistema WHERE id = 1").query(UUID.class).single();
        UUID gestor = jdbc.sql("SELECT id FROM usuarios WHERE papel = 'GESTOR'").query(UUID.class).single();
        assertThat(gestorInicial).isEqualTo(gestor);
        assertThat(jdbc.sql("""
                SELECT count(*) FROM codigos_redefinicao
                 WHERE usuario_id = :id AND tipo = 'EMERGENCIA' AND usado_em IS NULL AND invalidado_em IS NULL
                """).param("id", gestor).query(Long.class).single()).isEqualTo(10);
    }

    @Test
    @Order(2)
    void mesmoEmailAoMesmoTempoCriaUmaUnicaConta() throws Exception {
        ClienteApi api = new ClienteApi(mvc);
        String email = ClienteApi.emailUnico("duplicado");
        List<String> status = executarJuntos(i -> {
            // Varia maiúsculas e espaços: a normalização (U1) precisa tratar tudo como o mesmo e-mail.
            String variacao = i % 2 == 0 ? email.toUpperCase() : "  " + email + " ";
            return String.valueOf(api.cadastrar("Pessoa " + i, variacao, ClienteApi.SENHA, ClienteApi.ipUnico())
                .andReturn().getResponse().getStatus());
        });

        assertThat(status).filteredOn("201"::equals).hasSize(1);
        assertThat(status).filteredOn("409"::equals).hasSize(CADASTROS - 1);
        assertThat(jdbc.sql("SELECT count(*) FROM usuarios WHERE email = :e").param("e", email)
            .query(Long.class).single()).isEqualTo(1);
    }

    private interface Tarefa {
        String executar(int i) throws Exception;
    }

    /** Dispara todas as tarefas ao mesmo tempo: cada thread espera a largada antes de enviar a requisição. */
    private static List<String> executarJuntos(Tarefa tarefa) throws Exception {
        CountDownLatch largada = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(CADASTROS)) {
            List<Future<String>> futuros = new ArrayList<>();
            for (int i = 0; i < CADASTROS; i++) {
                int n = i;
                futuros.add(executor.submit(() -> {
                    largada.await();
                    return tarefa.executar(n);
                }));
            }
            largada.countDown();
            List<String> resultados = new ArrayList<>();
            for (Future<String> f : futuros) {
                resultados.add(f.get());
            }
            return resultados;
        }
    }
}
