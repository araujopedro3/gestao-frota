package br.com.gestaofrota.usuarios.infraestrutura;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/** O caminho sem Content-Length (envio "chunked"), que o MockMvc não consegue simular. */
class LimiteDoCorpoTest {

    private static MockHttpServletRequest semTamanho(String caminho, byte[] corpo) {
        var pedido = new MockHttpServletRequest("POST", caminho) {
            @Override
            public long getContentLengthLong() {
                return -1;
            }

            @Override
            public int getContentLength() {
                return -1;
            }
        };
        pedido.setContent(corpo);
        return pedido;
    }

    @Test
    void chunkedAcimaDoLimiteERecusadoSemChegarAoController() throws Exception {
        var resposta = new MockHttpServletResponse();
        var cadeia = new MockFilterChain();
        new LimiteDoCorpo().doFilter(semTamanho("/api/sync/push", new byte[LimiteDoCorpo.LIMITE_SINCRONIZACAO + 1]),
            resposta, cadeia);
        assertThat(resposta.getStatus()).isEqualTo(413);
        assertThat(resposta.getContentAsString()).contains("CORPO_GRANDE", "256 KB");
        assertThat(cadeia.getRequest()).as("o controller não foi chamado").isNull();
    }

    @Test
    void chunkedDentroDoLimiteChegaInteiroAoController() throws Exception {
        byte[] corpo = "{\"operacoes\":[]}".getBytes(StandardCharsets.UTF_8);
        var cadeia = new MockFilterChain();
        new LimiteDoCorpo().doFilter(semTamanho("/api/sync/push", corpo), new MockHttpServletResponse(), cadeia);
        HttpServletRequest recebido = (HttpServletRequest) cadeia.getRequest();
        assertThat(recebido.getInputStream().readAllBytes()).isEqualTo(corpo);
    }

    @Test
    void limitesPorCaminho() {
        assertThat(LimiteDoCorpo.limitePara("/api/sync/push")).isEqualTo(256 * 1024);
        assertThat(LimiteDoCorpo.limitePara("/api/gestor/viagens")).isEqualTo(64 * 1024);
        assertThat(LimiteDoCorpo.limitePara("/api/anexos")).isEqualTo(6 * 1024 * 1024);
    }
}
