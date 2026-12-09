package br.com.gestaofrota.relatorios.aplicacao;

import br.com.gestaofrota.compartilhado.dominio.ErroAplicacao;
import br.com.gestaofrota.usuarios.aplicacao.UsuarioAutenticado;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * Uma viagem inteira, para a planilha do gestor (etapa 10.6). Só leitura, por SQL, como o painel: os números saem
 * do banco e os indicadores usam as MESMAS regras do painel (despesas = não canceladas; recebido = não estornado;
 * divisão com 2 casas, meio para cima).
 */
@Service
public class FichaDaViagem {

    private final JdbcClient jdbc;

    public FichaDaViagem(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public record Viagem(UUID id, String status, String cliente, String origem, String destino, String coletaLocal,
                         String coletaEndereco, String coletaInfo, String entregaLocal, String entregaEndereco,
                         String entregaInfo, String placa, String modelo, String motorista, String carga,
                         BigDecimal pesoKg, LocalDate dataSaida, LocalDate dataChegada, LocalDate dataPrevistaEntrega,
                         Integer kmInicial, Integer kmFinal, BigDecimal frete, BigDecimal valorCarga,
                         BigDecimal outrosValores, String outrosValoresDescricao, String observacoes,
                         String observacoesFinalizacao, String motivoCancelamento) {
    }

    public record Despesa(LocalDate data, String categoria, BigDecimal valor, BigDecimal litros, String descricao,
                          String lancadaPor, boolean cancelada, String motivoCancelamento, String responsavel) {
    }

    public record Recebimento(LocalDate data, String forma, BigDecimal valor, String descricao, boolean estornado,
                              String motivoEstorno) {
    }

    public record Indicadores(BigDecimal despesas, BigDecimal lucro, BigDecimal margemPercentual, BigDecimal recebido,
                              BigDecimal aReceber, Integer km, BigDecimal fretePorKm, BigDecimal custoPorKm,
                              BigDecimal consumoKmPorLitro) {
    }

    public record Ficha(Viagem viagem, List<Despesa> despesas, List<Recebimento> recebimentos, Indicadores indicadores) {
    }

    public Ficha montar(UsuarioAutenticado ator, UUID id) {
        ator.exigirGestor();
        Viagem v = jdbc.sql("""
            SELECT v.*, c.placa, c.modelo, u.nome AS motorista
              FROM viagens v JOIN caminhoes c ON c.id = v.caminhao_id JOIN usuarios u ON u.id = v.motorista_id
             WHERE v.id = :id
            """).param("id", id).query((rs, i) -> new Viagem(id, rs.getString("status"), rs.getString("cliente"),
                rs.getString("origem"), rs.getString("destino"), rs.getString("coleta_local"),
                rs.getString("coleta_endereco"), rs.getString("coleta_info"), rs.getString("entrega_local"),
                rs.getString("entrega_endereco"), rs.getString("entrega_info"), rs.getString("placa"),
                rs.getString("modelo"), rs.getString("motorista"), rs.getString("carga"),
                rs.getBigDecimal("peso_kg"), rs.getObject("data_saida", LocalDate.class),
                rs.getObject("data_chegada", LocalDate.class), rs.getObject("data_prevista_entrega", LocalDate.class),
                (Integer) rs.getObject("km_inicial"), (Integer) rs.getObject("km_final"),
                rs.getBigDecimal("valor_frete"), rs.getBigDecimal("valor_carga"), rs.getBigDecimal("outros_valores"),
                rs.getString("outros_valores_descricao"), rs.getString("observacoes"),
                rs.getString("observacoes_finalizacao"), rs.getString("motivo_cancelamento")))
            .optional().orElseThrow(() -> ErroAplicacao.naoEncontrado("Viagem não encontrada."));

        List<Despesa> despesas = jdbc.sql("""
            SELECT d.data, d.categoria, d.valor, d.litros, d.descricao, u.nome AS lancada_por,
                   d.cancelado_em IS NOT NULL AS cancelada, d.motivo_cancelamento, r.nome AS responsavel
              FROM despesas d JOIN usuarios u ON u.id = d.criado_por LEFT JOIN usuarios r ON r.id = d.responsavel_id
             WHERE d.viagem_id = :id ORDER BY d.data, d.criado_em, d.id
            """).param("id", id).query((rs, i) -> new Despesa(rs.getObject("data", LocalDate.class),
                rs.getString("categoria"), rs.getBigDecimal("valor"), rs.getBigDecimal("litros"),
                rs.getString("descricao"), rs.getString("lancada_por"), rs.getBoolean("cancelada"),
                rs.getString("motivo_cancelamento"), rs.getString("responsavel"))).list();

        List<Recebimento> recebimentos = jdbc.sql("""
            SELECT data, forma, valor, descricao, cancelado_em IS NOT NULL AS estornado, motivo_estorno
              FROM recebimentos WHERE viagem_id = :id ORDER BY data, criado_em, id
            """).param("id", id).query((rs, i) -> new Recebimento(rs.getObject("data", LocalDate.class),
                rs.getString("forma"), rs.getBigDecimal("valor"), rs.getString("descricao"),
                rs.getBoolean("estornado"), rs.getString("motivo_estorno"))).list();

        return new Ficha(v, despesas, recebimentos, indicadores(v, despesas, recebimentos));
    }

    static Indicadores indicadores(Viagem v, List<Despesa> despesas, List<Recebimento> recebimentos) {
        BigDecimal gasto = despesas.stream().filter(d -> !d.cancelada()).map(Despesa::valor)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal litros = despesas.stream().filter(d -> !d.cancelada() && d.litros() != null).map(Despesa::litros)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal recebido = recebimentos.stream().filter(r -> !r.estornado()).map(Recebimento::valor)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal lucro = v.frete().subtract(gasto);
        Integer km = v.kmInicial() != null && v.kmFinal() != null ? v.kmFinal() - v.kmInicial() : null;
        boolean temKm = km != null && km > 0;
        BigDecimal kmDec = temKm ? BigDecimal.valueOf(km) : null;
        return new Indicadores(gasto, lucro,
            v.frete().signum() > 0 ? PainelDoGestor.dividir(lucro.multiply(BigDecimal.valueOf(100)), v.frete()) : null,
            recebido, v.frete().subtract(recebido), km,
            temKm ? PainelDoGestor.dividir(v.frete(), kmDec) : null,
            temKm ? PainelDoGestor.dividir(gasto, kmDec) : null,
            temKm && litros.signum() > 0 ? PainelDoGestor.dividir(kmDec, litros) : null);
    }
}
