package br.com.gestaofrota.financeiro.aplicacao;

import br.com.gestaofrota.financeiro.dominio.DespesaRepositorio;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Despesas para o pull do motorista (SINCRONIZACAO.md §4.3): só as que ELE lançou, em viagens que ainda são dele.
 * As despesas administrativas do gestor nunca vão para o aparelho do motorista.
 */
@Service
public class DespesasParaSincronizacao {

    /** Mesmo formato do {@code DespesaDto} da API (§5.3): dinheiro e litros como texto. */
    public record DespesaDoMotorista(UUID id, long versao, UUID viagemId, String categoria, String valor, String litros,
                                     java.time.LocalDate data, String descricao, java.time.Instant ocorridoEm,
                                     boolean cancelada, String motivoCancelamento, UUID responsavelId) {

        static DespesaDoMotorista de(Despesas.DespesaResumo d) {
            return new DespesaDoMotorista(d.id(), d.versao(), d.viagemId(), d.categoria().name(),
                br.com.gestaofrota.compartilhado.dominio.Dinheiro.texto(d.valor()),
                d.litros() == null ? null : d.litros().stripTrailingZeros().toPlainString(), d.data(), d.descricao(),
                d.ocorridoEm(), d.cancelada(), d.motivoCancelamento(), d.responsavelId());
        }
    }

    private final DespesaRepositorio despesas;
    private final JdbcClient jdbc;

    DespesasParaSincronizacao(DespesaRepositorio despesas, JdbcClient jdbc) {
        this.despesas = despesas;
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public List<UUID> idsDoMotorista(UUID motoristaId) {
        return jdbc.sql("""
                SELECT d.id FROM despesas d JOIN viagens v ON v.id = d.viagem_id
                 WHERE v.motorista_id = :m
                   AND (d.criado_por = :m OR (d.categoria = 'MULTA' AND d.responsavel_id = :m)) ORDER BY d.id
                """).param("m", motoristaId).query(UUID.class).list();
    }

    @Transactional(readOnly = true)
    public Map<UUID, DespesaDoMotorista> doMotorista(Collection<UUID> ids, UUID motoristaId) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        List<UUID> visiveis = jdbc.sql("""
                SELECT d.id FROM despesas d JOIN viagens v ON v.id = d.viagem_id
                 WHERE d.id IN (:ids) AND v.motorista_id = :m
                   AND (d.criado_por = :m OR (d.categoria = 'MULTA' AND d.responsavel_id = :m))
                """).param("ids", List.copyOf(ids)).param("m", motoristaId).query(UUID.class).list();
        Map<UUID, DespesaDoMotorista> r = new LinkedHashMap<>();
        despesas.findAllById(visiveis)
            .forEach(d -> r.put(d.getId(),
                DespesaDoMotorista.de(Despesas.DespesaResumo.de(d).vistaPeloMotorista(motoristaId))));
        return r;
    }
}
