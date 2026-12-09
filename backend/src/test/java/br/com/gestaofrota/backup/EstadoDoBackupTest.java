package br.com.gestaofrota.backup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.gestaofrota.PostgresTeste;
import br.com.gestaofrota.RelogioDeTeste;
import br.com.gestaofrota.backup.aplicacao.EspacoNoBanco;
import br.com.gestaofrota.backup.aplicacao.EstadoDoBackup;
import br.com.gestaofrota.backup.aplicacao.EstadoDoBackup.Execucao;
import br.com.gestaofrota.backup.aplicacao.EstadoDoBackup.Situacao;
import br.com.gestaofrota.operacao.Cenario;
import br.com.gestaofrota.usuarios.ClienteApi;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;

/** Fase 8: a faixa de aviso do backup, que só o gestor vê. */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresTeste.class, RelogioDeTeste.Config.class})
@TestPropertySource(properties = "teste.banco=operacao")
class EstadoDoBackupTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    Cenario c;
    ClienteApi api;

    @BeforeEach
    void preparar() {
        c = new Cenario(mvc, jdbc);
        api = c.api;
        // A tabela só tem o histórico de execuções; outras classes de teste (o backup de verdade) também gravam nela.
        jdbc.sql("DELETE FROM backups").update();
    }

    @Test
    void regraDaFaixa() {
        Instant agora = Instant.parse("2026-12-09T12:00:00Z");
        Instant ontem = agora.minus(Duration.ofHours(24));
        assertThat(EstadoDoBackup.situacao(null, null, agora)).isEqualTo(Situacao.NUNCA);
        assertThat(EstadoDoBackup.situacao(new Execucao(ontem, true, null), ontem, agora)).isEqualTo(Situacao.OK);
        assertThat(EstadoDoBackup.situacao(new Execucao(agora, false, "envio"), ontem, agora))
            .as("a falha mais recente aparece mesmo com um sucesso ontem").isEqualTo(Situacao.FALHOU);
        Instant ha36h = agora.minus(EstadoDoBackup.LIMITE);
        assertThat(EstadoDoBackup.situacao(new Execucao(ha36h, true, null), ha36h, agora)).as("36 h em ponto")
            .isEqualTo(Situacao.OK);
        Instant ha37h = agora.minus(Duration.ofHours(37));
        assertThat(EstadoDoBackup.situacao(new Execucao(ha37h, true, null), ha37h, agora))
            .as("o agendamento parou (ex.: GitHub desligou o workflow)").isEqualTo(Situacao.ATRASADO);
    }

    @Test
    void gestorVeASituacaoEAEtapaQueFalhouSemAMensagemTecnica() throws Exception {
        assertThat(estado().get("situacao").asString()).isEqualTo("NUNCA");

        inserir("BACKUP", true, null, "now() - interval '2 hours'");
        inserir("TESTE_RESTAURACAO", true, null, "now() - interval '1 hour'");
        JsonNode ok = estado();
        assertThat(ok.get("situacao").asString()).isEqualTo("OK");
        assertThat(ok.get("ultimoTesteRestauracao").get("sucesso").asBoolean()).isTrue();

        inserir("BACKUP", false, "envio", "now()");
        JsonNode falhou = estado();
        assertThat(falhou.get("situacao").asString()).isEqualTo("FALHOU");
        assertThat(falhou.get("ultimaExecucao").get("etapa").asString()).isEqualTo("envio");
        assertThat(falhou.get("ultimoSucessoEm").isNull()).isFalse();
        assertThat(falhou.toString()).doesNotContain("mensagem", "rclone");
    }

    @Test
    void backupParadoHaMaisDe36HorasViraAtrasado() throws Exception {
        inserir("BACKUP", true, null, "now() - interval '40 hours'");
        assertThat(estado().get("situacao").asString()).isEqualTo("ATRASADO");
    }

    @Test
    void motoristaNaoVeOEstadoDoBackup() throws Exception {
        var motorista = c.motorista("Motorista Sem Backup");
        api.getCom(motorista.tokenAcesso(), "/api/gestor/backup").andExpect(status().isForbidden());
    }

    // ---------------------------------------------------------------- espaço no banco (Fase 9)

    @Test
    void regraDoEspaco() {
        long gb = 1024L * 1024 * 1024;
        assertThat(EspacoNoBanco.calcular(gb * 69 / 100, gb).situacao()).isEqualTo(EspacoNoBanco.Situacao.OK);
        assertThat(EspacoNoBanco.calcular(gb * 70 / 100 + 1, gb).situacao()).isEqualTo(EspacoNoBanco.Situacao.ATENCAO);
        assertThat(EspacoNoBanco.calcular(gb * 95 / 100, gb).situacao()).isEqualTo(EspacoNoBanco.Situacao.CRITICO);
        assertThat(EspacoNoBanco.calcular(gb * 2, gb).percentual()).isEqualTo(100);
    }

    @Test
    void gestorVeOEspacoMedidoNoPostgres() throws Exception {
        JsonNode e = api.ler(api.getCom(c.gestor(), "/api/gestor/espaco").andExpect(status().isOk()));
        long usado = e.get("usadoBytes").asLong();
        long real = jdbc.sql("SELECT pg_database_size(current_database())").query(Long.class).single();
        assertThat(usado).isPositive().isCloseTo(real, org.assertj.core.data.Percentage.withPercentage(5));
        assertThat(e.get("limiteBytes").asLong()).isEqualTo(1024L * 1024 * 1024);
        assertThat(e.get("situacao").asString()).isEqualTo("OK");
    }

    @Test
    void motoristaNaoVeOEspaco() throws Exception {
        var motorista = c.motorista("Motorista Sem Espaco");
        api.getCom(motorista.tokenAcesso(), "/api/gestor/espaco").andExpect(status().isForbidden());
    }

    private JsonNode estado() throws Exception {
        return api.ler(api.getCom(c.gestor(), "/api/gestor/backup").andExpect(status().isOk()));
    }

    private void inserir(String tipo, boolean sucesso, String etapa, String quando) {
        jdbc.sql("INSERT INTO backups (tipo, sucesso, iniciado_em, registrado_em, etapa, mensagem) "
                + "VALUES (:tipo, :sucesso, " + quando + ", " + quando + ", :etapa, 'rclone copyto falhou (código 5)')")
            .param("tipo", tipo).param("sucesso", sucesso).param("etapa", etapa).update();
    }
}
