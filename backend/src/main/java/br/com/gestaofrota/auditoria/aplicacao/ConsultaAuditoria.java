package br.com.gestaofrota.auditoria.aplicacao;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.stereotype.Service;

/** Consulta da auditoria (somente leitura; a tabela não aceita alteração). */
@Service
public class ConsultaAuditoria {

    private final JdbcClient jdbc;
    private final ZoneId zona;

    ConsultaAuditoria(JdbcClient jdbc, @Value("${app.zona}") String zona) {
        this.jdbc = jdbc;
        this.zona = ZoneId.of(zona);
    }

    public record ItemAuditoria(
        UUID id,
        UUID usuarioId,
        String usuarioNome,
        UUID dispositivoId,
        String entidade,
        UUID entidadeId,
        String operacao,
        String valoresAnteriores,
        String valoresPosteriores,
        String justificativa,
        OffsetDateTime dataServidor) {
    }

    @Transactional(readOnly = true)
    public List<ItemAuditoria> consultar(String entidade, UUID entidadeId, UUID usuarioId, LocalDate de, LocalDate ate,
                                         int pagina, int tamanho) {

        int limite = Math.clamp(tamanho, 1, 200);
        return jdbc.sql("""
                SELECT a.id, a.usuario_id, u.nome AS usuario_nome, a.dispositivo_id, a.entidade, a.entidade_id,
                       a.operacao, a.valores_anteriores::text AS antes, a.valores_posteriores::text AS depois,
                       a.justificativa, a.data_servidor
                  FROM auditoria a LEFT JOIN usuarios u ON u.id = a.usuario_id
                 WHERE (CAST(:entidade AS varchar) IS NULL OR a.entidade = :entidade)
                   AND (CAST(:entidadeId AS uuid) IS NULL OR a.entidade_id = :entidadeId)
                   AND (CAST(:usuarioId AS uuid) IS NULL OR a.usuario_id = :usuarioId)
                   AND (CAST(:inicio AS timestamptz) IS NULL OR a.data_servidor >= :inicio)
                   AND (CAST(:fim AS timestamptz) IS NULL OR a.data_servidor < :fim)
                 ORDER BY a.data_servidor DESC, a.id
                 LIMIT :limite OFFSET :deslocamento
                """)
            .param("entidade", entidade)
            .param("entidadeId", entidadeId)
            .param("usuarioId", usuarioId)
            .param("inicio", de == null ? null : de.atStartOfDay(zona).toOffsetDateTime())
            .param("fim", ate == null ? null : ate.plusDays(1).atStartOfDay(zona).toOffsetDateTime())
            .param("limite", limite)
            .param("deslocamento", Math.max(pagina, 0) * limite)
            .query((rs, i) -> new ItemAuditoria(
                rs.getObject("id", UUID.class),
                rs.getObject("usuario_id", UUID.class),
                rs.getString("usuario_nome"),
                rs.getObject("dispositivo_id", UUID.class),
                rs.getString("entidade"),
                rs.getObject("entidade_id", UUID.class),
                rs.getString("operacao"),
                rs.getString("antes"),
                rs.getString("depois"),
                rs.getString("justificativa"),
                rs.getObject("data_servidor", OffsetDateTime.class)))
            .list();
    }
}
