package br.com.gestaofrota.compartilhado.aplicacao;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Anota "esta entidade mudou" na tabela {@code alteracoes}, que alimenta o pull incremental (D-014, D-024).
 *
 * <p><b>Por que o bloqueio:</b> uma SEQUENCE sozinha entrega números fora da ordem de commit. A transação A pega o
 * 10, a B pega o 11 e confirma primeiro; um aparelho lê "até o 11" e, quando o 10 aparece, já passou dele. Com o
 * {@code pg_advisory_xact_lock}, quem pega um número segura a fila até o commit, então números menores sempre
 * confirmam antes. Por isso os casos de uso chamam este registro no FIM, logo antes de terminar.
 */
@Service
public class RegistroDeAlteracoes {

    public enum Entidade {
        VIAGEM, DESPESA, RECEBIMENTO, CAMINHAO, USUARIO, HISTORICO_VIAGEM
    }

    /** Número arbitrário e fixo que identifica esta trava entre todas as conexões. */
    private static final long TRAVA = 7_311_2026L;

    private final JdbcClient jdbc;
    private final Clock relogio;

    RegistroDeAlteracoes(JdbcClient jdbc, Clock relogio) {
        this.jdbc = jdbc;
        this.relogio = relogio;
    }

    /**
     * @param motoristaId de quem é o dado, para o pull do motorista; nulo quando ele não deve receber
     * @param motoristaAnteriorId quem deixou de ver o dado (ex.: viagem passada a outro motorista)
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void registrar(Entidade entidade, UUID id, UUID motoristaId, UUID motoristaAnteriorId) {
        jdbc.sql("SELECT pg_advisory_xact_lock(:trava)").param("trava", TRAVA).query(Object.class).optional();
        jdbc.sql("""
                INSERT INTO alteracoes (seq, entidade, entidade_id, motorista_id, motorista_anterior_id, registrado_em)
                VALUES (nextval('alteracoes_seq'), :entidade, :id, :motorista, :anterior, :agora)
                """)
            .param("entidade", entidade.name()).param("id", id).param("motorista", motoristaId)
            .param("anterior", motoristaAnteriorId)
            .param("agora", OffsetDateTime.ofInstant(relogio.instant(), ZoneOffset.UTC))
            .update();
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void registrar(Entidade entidade, UUID id, UUID motoristaId) {
        registrar(entidade, id, motoristaId, null);
    }

    /** Uma linha de {@code alteracoes}: "esta entidade mudou", sem o conteúdo (o pull busca o estado atual). */
    public record Alteracao(long seq, Entidade entidade, UUID id, UUID motoristaId, UUID motoristaAnteriorId) {
    }

    /**
     * Alterações depois de {@code seq} que interessam a este motorista: as dele e as que SAÍRAM da visão dele
     * (ex.: viagem passada a outro motorista). Ordem do {@code seq}, que é a ordem de confirmação (D-014).
     */
    @Transactional(readOnly = true)
    public List<Alteracao> doMotorista(long depoisDe, UUID motoristaId, int limite) {
        return jdbc.sql("""
                SELECT seq, entidade, entidade_id, motorista_id, motorista_anterior_id
                  FROM alteracoes
                 WHERE seq > :seq AND (motorista_id = :m OR motorista_anterior_id = :m)
                 ORDER BY seq
                 LIMIT :limite
                """)
            .param("seq", depoisDe).param("m", motoristaId).param("limite", limite)
            .query((rs, i) -> new Alteracao(rs.getLong("seq"), Entidade.valueOf(rs.getString("entidade")),
                rs.getObject("entidade_id", UUID.class), rs.getObject("motorista_id", UUID.class),
                rs.getObject("motorista_anterior_id", UUID.class)))
            .list();
    }

    /** Todas as alterações depois de {@code seq}: o gestor vê a frota inteira (pull do gestor, Fase 6). */
    @Transactional(readOnly = true)
    public List<Alteracao> todas(long depoisDe, int limite) {
        return jdbc.sql("""
                SELECT seq, entidade, entidade_id, motorista_id, motorista_anterior_id
                  FROM alteracoes WHERE seq > :seq ORDER BY seq LIMIT :limite
                """)
            .param("seq", depoisDe).param("limite", limite)
            .query((rs, i) -> new Alteracao(rs.getLong("seq"), Entidade.valueOf(rs.getString("entidade")),
                rs.getObject("entidade_id", UUID.class), rs.getObject("motorista_id", UUID.class),
                rs.getObject("motorista_anterior_id", UUID.class)))
            .list();
    }

    /** Maior {@code seq} já confirmado (0 se nada mudou ainda): o ponto de partida de uma carga completa. */
    @Transactional(readOnly = true)
    public long seqAtual() {
        return jdbc.sql("SELECT coalesce(max(seq), 0) FROM alteracoes").query(Long.class).single();
    }

    /**
     * Identifica "esta encarnação" do banco. Muda quando o banco é restaurado de um backup: os {@code seq} voltam
     * para trás, e um cursor antigo pularia dados (SINCRONIZACAO.md §4.4).
     */
    @Transactional(readOnly = true)
    public UUID epoca() {
        return jdbc.sql("SELECT epoca_sincronizacao FROM sistema WHERE id = 1").query(UUID.class).single();
    }
}
