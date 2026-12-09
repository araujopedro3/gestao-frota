package br.com.gestaofrota.viagens.aplicacao;

import br.com.gestaofrota.compartilhado.aplicacao.RegistroDeAlteracoes;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Linha do tempo da viagem (§7.9). Só inserção: o gatilho do banco recusa UPDATE e DELETE.
 *
 * <p>{@code visivelMotorista} é decidido AQUI, no servidor, na gravação: {@code FRETE_ALTERADO} nasce invisível.
 * E, mesmo nos eventos visíveis, o motorista recebe só o tipo e a data, nunca os {@code detalhes} (que podem ter o
 * motivo do cancelamento ou valores).
 */
@Service
public class HistoricoDeViagens {

    public enum Evento {
        CRIADA(true), INICIADA(true), FINALIZADA(true), CANCELADA(true), MOTORISTA_ALTERADO(true),
        CAMINHAO_ALTERADO(true), KM_CORRIGIDO(true), FRETE_ALTERADO(false), DADOS_ALTERADOS(true), AVISO(true);

        final boolean visivelMotorista;

        Evento(boolean visivel) {
            this.visivelMotorista = visivel;
        }
    }

    public record ItemHistorico(UUID id, String evento, Map<String, Object> detalhes, UUID usuarioId, String usuarioNome,
                                Instant ocorridoEm) {
    }

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final RegistroDeAlteracoes alteracoes;
    private final Clock relogio;

    HistoricoDeViagens(JdbcClient jdbc, JsonMapper json, RegistroDeAlteracoes alteracoes, Clock relogio) {
        this.jdbc = jdbc;
        this.json = json;
        this.alteracoes = alteracoes;
        this.relogio = relogio;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void registrar(UUID viagemId, UUID motoristaDaViagem, Evento evento, Map<String, ?> detalhes,
                          UUID usuarioId, UUID dispositivoId) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO historico_viagens (id, viagem_id, evento, detalhes, visivel_motorista, usuario_id,
                                               dispositivo_id, ocorrido_em)
                VALUES (:id, :viagem, :evento, CAST(:detalhes AS jsonb), :visivel, :usuario, :dispositivo, :agora)
                """)
            .param("id", id).param("viagem", viagemId).param("evento", evento.name())
            .param("detalhes", detalhes == null || detalhes.isEmpty() ? null : json.writeValueAsString(detalhes))
            .param("visivel", evento.visivelMotorista).param("usuario", usuarioId).param("dispositivo", dispositivoId)
            .param("agora", OffsetDateTime.ofInstant(relogio.instant(), ZoneOffset.UTC))
            .update();
        alteracoes.registrar(RegistroDeAlteracoes.Entidade.HISTORICO_VIAGEM, id,
            evento.visivelMotorista ? motoristaDaViagem : null);
    }

    @Transactional(readOnly = true)
    public List<ItemHistorico> listar(UUID viagemId, boolean paraMotorista) {
        return jdbc.sql("""
                SELECT h.id, h.evento, h.detalhes::text AS detalhes, h.usuario_id, u.nome, h.ocorrido_em
                  FROM historico_viagens h JOIN usuarios u ON u.id = h.usuario_id
                 WHERE h.viagem_id = :viagem AND (NOT :motorista OR h.visivel_motorista)
                 ORDER BY h.ocorrido_em, h.id
                """)
            .param("viagem", viagemId).param("motorista", paraMotorista)
            .query((rs, i) -> new ItemHistorico(rs.getObject("id", UUID.class), rs.getString("evento"),
                paraMotorista ? null : lerDetalhes(rs.getString("detalhes")), rs.getObject("usuario_id", UUID.class),
                rs.getString("nome"), rs.getObject("ocorrido_em", OffsetDateTime.class).toInstant()))
            .list();
    }

    /** Evento com a viagem a que pertence: é assim que o aparelho do gestor o guarda (pull, Fase 6). */
    public record ItemDaViagem(UUID viagemId, ItemHistorico item) {
    }

    @Transactional(readOnly = true)
    public List<UUID> idsParaSincronizacao() {
        return jdbc.sql("SELECT id FROM historico_viagens ORDER BY id").query(UUID.class).list();
    }

    @Transactional(readOnly = true)
    public List<ItemDaViagem> porIds(java.util.Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("""
                SELECT h.id, h.viagem_id, h.evento, h.detalhes::text AS detalhes, h.usuario_id, u.nome, h.ocorrido_em
                  FROM historico_viagens h JOIN usuarios u ON u.id = h.usuario_id
                 WHERE h.id IN (:ids)
                """)
            .param("ids", List.copyOf(ids))
            .query((rs, i) -> new ItemDaViagem(rs.getObject("viagem_id", UUID.class),
                new ItemHistorico(rs.getObject("id", UUID.class), rs.getString("evento"),
                    lerDetalhes(rs.getString("detalhes")), rs.getObject("usuario_id", UUID.class), rs.getString("nome"),
                    rs.getObject("ocorrido_em", OffsetDateTime.class).toInstant())))
            .list();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> lerDetalhes(String texto) {
        return texto == null ? null : json.readValue(texto, Map.class);
    }
}
