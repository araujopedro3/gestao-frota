package br.com.gestaofrota.auditoria.aplicacao;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Registra a auditoria (§7.8, docs/SEGURANCA.md §8). Exige uma transação já aberta ({@code MANDATORY}): o registro
 * nasce e morre junto com a alteração que descreve. Se a alteração for desfeita, a auditoria também é.
 */
@Service
public class Auditoria {

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final Clock relogio;

    Auditoria(JdbcClient jdbc, JsonMapper json, Clock relogio) {
        this.jdbc = jdbc;
        this.json = json;
        this.relogio = relogio;
    }

    /** Quem fez, de qual aparelho, em qual registro, o que mudou (antes e depois) e por quê. */
    public record Registro(
        UUID usuarioId,
        UUID dispositivoId,
        String entidade,
        UUID entidadeId,
        String operacao,
        Map<String, ?> antes,
        Map<String, ?> depois,
        String justificativa) {

        public static Registro de(UUID usuarioId, UUID dispositivoId, String entidade, UUID entidadeId, String operacao) {
            return new Registro(usuarioId, dispositivoId, entidade, entidadeId, operacao, null, null, null);
        }

        public Registro comAntesEDepois(Map<String, ?> antes, Map<String, ?> depois) {
            return new Registro(usuarioId, dispositivoId, entidade, entidadeId, operacao, antes, depois, justificativa);
        }

        public Registro comJustificativa(String texto) {
            return new Registro(usuarioId, dispositivoId, entidade, entidadeId, operacao, antes, depois, texto);
        }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void registrar(Registro r) {
        Instant agora = relogio.instant();
        jdbc.sql("""
                INSERT INTO auditoria (id, usuario_id, dispositivo_id, entidade, entidade_id, operacao,
                                       valores_anteriores, valores_posteriores, justificativa, data_servidor)
                VALUES (:id, :usuario, :dispositivo, :entidade, :entidadeId, :operacao,
                        CAST(:antes AS jsonb), CAST(:depois AS jsonb), :justificativa, :data)
                """)
            .param("id", UUID.randomUUID())
            .param("usuario", r.usuarioId())
            .param("dispositivo", r.dispositivoId())
            .param("entidade", r.entidade())
            .param("entidadeId", r.entidadeId())
            .param("operacao", r.operacao())
            .param("antes", r.antes() == null ? null : json.writeValueAsString(r.antes()))
            .param("depois", r.depois() == null ? null : json.writeValueAsString(r.depois()))
            .param("justificativa", r.justificativa())
            .param("data", OffsetDateTime.ofInstant(agora, ZoneOffset.UTC))
            .update();
    }
}
