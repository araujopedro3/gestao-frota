package br.com.gestaofrota.backup.aplicacao;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Situação do backup para a faixa de aviso do gestor (D-041). Só leitura: quem grava a tabela {@code backups} é a
 * ferramenta de backup, no GitHub Actions.
 */
@Service
public class EstadoDoBackup {

    /** Sem backup bem-sucedido há mais que isto, o aviso aparece (a execução é diária; 36 h dá folga a atrasos). */
    public static final Duration LIMITE = Duration.ofHours(36);

    /** NUNCA: nenhum backup registrado; FALHOU: a última execução falhou; ATRASADO: último sucesso há mais de 36 h. */
    public enum Situacao { OK, NUNCA, FALHOU, ATRASADO }

    public record Execucao(Instant em, boolean sucesso, String etapa) {
    }

    public record Estado(Situacao situacao, Instant ultimoSucessoEm, Execucao ultimaExecucao,
                         Execucao ultimoTesteRestauracao) {
    }

    private final JdbcClient jdbc;
    private final Clock relogio;

    EstadoDoBackup(JdbcClient jdbc, Clock relogio) {
        this.jdbc = jdbc;
        this.relogio = relogio;
    }

    @Transactional(readOnly = true)
    public Estado consultar() {
        Optional<Execucao> ultima = ultima("BACKUP", false);
        Optional<Execucao> sucesso = ultima("BACKUP", true);
        Optional<Execucao> teste = ultima("TESTE_RESTAURACAO", false);
        Instant ultimoSucessoEm = sucesso.map(Execucao::em).orElse(null);
        return new Estado(situacao(ultima.orElse(null), ultimoSucessoEm, relogio.instant()), ultimoSucessoEm,
            ultima.orElse(null), teste.orElse(null));
    }

    /** Regra pura (testada sem banco). A falha mais recente tem prioridade sobre o atraso. */
    public static Situacao situacao(Execucao ultima, Instant ultimoSucessoEm, Instant agora) {
        if (ultima == null) {
            return Situacao.NUNCA;
        }
        if (!ultima.sucesso()) {
            return Situacao.FALHOU;
        }
        if (ultimoSucessoEm == null || Duration.between(ultimoSucessoEm, agora).compareTo(LIMITE) > 0) {
            return Situacao.ATRASADO;
        }
        return Situacao.OK;
    }

    private Optional<Execucao> ultima(String tipo, boolean soSucesso) {
        return jdbc.sql("""
                SELECT registrado_em, sucesso, etapa FROM backups
                WHERE tipo = :tipo AND (sucesso OR NOT :soSucesso)
                ORDER BY registrado_em DESC LIMIT 1""")
            .param("tipo", tipo).param("soSucesso", soSucesso)
            .query((rs, i) -> new Execucao(rs.getObject("registrado_em", OffsetDateTime.class).toInstant(),
                rs.getBoolean("sucesso"), rs.getString("etapa")))
            .optional();
    }
}
