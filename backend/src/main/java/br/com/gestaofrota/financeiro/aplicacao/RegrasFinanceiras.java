package br.com.gestaofrota.financeiro.aplicacao;

import br.com.gestaofrota.compartilhado.dominio.Dinheiro;
import br.com.gestaofrota.compartilhado.dominio.ErroAplicacao;
import br.com.gestaofrota.viagens.aplicacao.RegrasFinanceirasDaViagem;
import java.math.BigDecimal;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Implementa, em {@code financeiro}, a interface que {@code viagens} declarou. As somas são feitas pelo PostgreSQL
 * sobre {@code NUMERIC}: exatas, sem ponto flutuante em nenhum momento.
 */
@Component
class RegrasFinanceiras implements RegrasFinanceirasDaViagem {

    private final JdbcClient jdbc;

    RegrasFinanceiras(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void exigirFreteNaoMenorQueRecebido(UUID viagemId, BigDecimal novoFrete) {
        BigDecimal recebido = totalRecebido(viagemId);
        if (novoFrete.compareTo(recebido) < 0) {
            throw ErroAplicacao.regra("FRETE_ABAIXO_DO_RECEBIDO", "O frete não pode ficar abaixo do que já foi recebido ("
                + Dinheiro.exibir(recebido) + "). Estorne recebimentos antes de reduzir o frete.");
        }
    }

    BigDecimal totalRecebido(UUID viagemId) {
        return jdbc.sql("SELECT coalesce(sum(valor), 0) FROM recebimentos WHERE viagem_id = :v AND cancelado_em IS NULL")
            .param("v", viagemId).query(BigDecimal.class).single().setScale(2);
    }

    @Override
    public Map<UUID, Totais> totais(Collection<UUID> viagens) {
        Map<UUID, Totais> resultado = new HashMap<>();
        if (viagens.isEmpty()) {
            return resultado;
        }
        List<UUID> ids = List.copyOf(viagens);
        jdbc.sql("""
                SELECT v.id,
                       (SELECT coalesce(sum(d.valor), 0) FROM despesas d
                         WHERE d.viagem_id = v.id AND d.cancelado_em IS NULL) AS despesas,
                       (SELECT coalesce(sum(r.valor), 0) FROM recebimentos r
                         WHERE r.viagem_id = v.id AND r.cancelado_em IS NULL) AS recebido
                  FROM viagens v WHERE v.id IN (:ids)
                """)
            .param("ids", ids)
            .query((rs, i) -> resultado.put(rs.getObject("id", UUID.class),
                new Totais(rs.getBigDecimal("despesas").setScale(2), rs.getBigDecimal("recebido").setScale(2))))
            .list();
        return resultado;
    }
}
