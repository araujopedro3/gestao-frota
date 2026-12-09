package br.com.gestaofrota.relatorios.aplicacao;

import br.com.gestaofrota.compartilhado.dominio.ErroAplicacao;
import br.com.gestaofrota.usuarios.aplicacao.UsuarioAutenticado;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Painel do gestor (Fase 7, prompt master §10.2). Módulo SÓ DE LEITURA: lê as tabelas por SQL e não chama nem
 * altera nada dos outros módulos (lado de consulta; as regras de escrita continuam nos casos de uso de cada um).
 *
 * <p>Critérios (D-038, decisão A do plano):
 * <ul>
 *   <li><b>Resultado</b> (frete, despesas, lucro, margem, KM, por km, consumo, mensal, categorias, por caminhão e
 *       por motorista): só viagens CONCLUÍDAS, no mês da DATA DE CHEGADA. O resultado só fecha no fim da viagem;
 *       canceladas ficam fora (regra 8.1-10). Despesas da viagem = todas as não canceladas, de qualquer data.</li>
 *   <li><b>Caixa</b>: recebimentos não estornados e despesas não canceladas pela PRÓPRIA data, no período, de
 *       qualquer viagem (inclusive cancelada: o dinheiro saiu de verdade).</li>
 *   <li><b>A receber geral</b>: posição de hoje, sem período: frete − recebido das viagens não canceladas.</li>
 * </ul>
 * Arredondamento meio-para-cima com 2 casas, só nos indicadores calculados (o mesmo da ficha, financas.ts).
 */
@Service
public class PainelDoGestor {

    /** Proteção contra consultas enormes por engano (ex.: ano digitado errado). */
    static final int MAXIMO_DE_MESES = 60;

    private final JdbcClient jdbc;

    public PainelDoGestor(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public record Filtro(LocalDate de, LocalDate ate, UUID caminhaoId, UUID motoristaId) {
    }

    /** Uma viagem concluída no período, com os totais dela. Base de tudo o que é "resultado". */
    public record ViagemNoPeriodo(UUID id, LocalDate dataChegada, String origem, String destino, UUID caminhaoId,
                                  String placa, String modelo, UUID motoristaId, String motorista, BigDecimal frete,
                                  BigDecimal despesas, BigDecimal recebido, Integer km, BigDecimal litros) {

        public BigDecimal lucro() {
            return frete.subtract(despesas);
        }
    }

    public record Resultado(int viagens, BigDecimal frete, BigDecimal despesas, BigDecimal lucro,
                            BigDecimal margemPercentual, long km, BigDecimal fretePorKm, BigDecimal custoPorKm,
                            BigDecimal consumoKmPorLitro) {
    }

    public record Caixa(BigDecimal recebimentos, BigDecimal despesasPagas, BigDecimal saldo) {
    }

    public record EmAberto(int viagens, BigDecimal frete) {
    }

    public record Mes(YearMonth mes, BigDecimal frete, BigDecimal despesas, BigDecimal lucro) {
    }

    public record Categoria(String categoria, BigDecimal total) {
    }

    public record Grupo(UUID id, String nome, String detalhe, Resultado resultado) {
    }

    public record Painel(Filtro filtro, Resultado resultado, Caixa caixa, BigDecimal aReceberGeral,
                         EmAberto emAndamento, EmAberto planejadas, List<Mes> mensal, List<Categoria> porCategoria,
                         List<Grupo> porCaminhao, List<Grupo> porMotorista, List<ViagemNoPeriodo> viagens) {
    }

    @Transactional(readOnly = true)
    public Painel montar(UsuarioAutenticado ator, Filtro f) {
        ator.exigirGestor();
        validar(f);
        List<ViagemNoPeriodo> viagens = viagensConcluidas(f);
        return new Painel(f, resultado(viagens), caixa(f), aReceberGeral(f), emAberto(f, "EM_ANDAMENTO"),
            emAberto(f, "PLANEJADA"), mensal(f, viagens), porCategoria(f),
            agrupar(viagens, ViagemNoPeriodo::caminhaoId, ViagemNoPeriodo::placa, ViagemNoPeriodo::modelo),
            agrupar(viagens, ViagemNoPeriodo::motoristaId, ViagemNoPeriodo::motorista, v -> null),
            viagens);
    }

    static void validar(Filtro f) {
        if (f.de() == null || f.ate() == null) {
            throw ErroAplicacao.dadosInvalidos("PERIODO_OBRIGATORIO", "Informe o início e o fim do período.");
        }
        if (f.ate().isBefore(f.de())) {
            throw ErroAplicacao.dadosInvalidos("PERIODO_INVERTIDO", "O fim do período é anterior ao início.");
        }
        if (YearMonth.from(f.de()).plusMonths(MAXIMO_DE_MESES).isBefore(YearMonth.from(f.ate()))) {
            throw ErroAplicacao.dadosInvalidos("PERIODO_LONGO", "Escolha um período de até 5 anos.");
        }
    }

    // ------------------------------------------------------------------ consultas

    private static final String FILTRO_VIAGEM = """
         AND (CAST(:caminhao AS uuid) IS NULL OR v.caminhao_id = CAST(:caminhao AS uuid))
         AND (CAST(:motorista AS uuid) IS NULL OR v.motorista_id = CAST(:motorista AS uuid))
        """;

    /**
     * Data em que a viagem concluída entra no período: a chegada informada, ou o dia da finalização (horário de
     * Brasília, relógio do servidor) se a chegada for depois dele. Antes da regra que barra data futura, a chegada
     * foi usada como previsão, e a viagem já concluída ficava fora do lucro (correção da 10.5).
     */
    static final String DATA_DA_VIAGEM =
        "LEAST(v.data_chegada, (v.finalizado_em AT TIME ZONE 'America/Sao_Paulo')::date)";

    private JdbcClient.StatementSpec comFiltro(String sql, Filtro f) {
        return jdbc.sql(sql.replace("{DATA_DA_VIAGEM}", DATA_DA_VIAGEM)).param("de", f.de()).param("ate", f.ate())
            .param("caminhao", f.caminhaoId() == null ? null : f.caminhaoId().toString())
            .param("motorista", f.motoristaId() == null ? null : f.motoristaId().toString());
    }

    private List<ViagemNoPeriodo> viagensConcluidas(Filtro f) {
        return comFiltro("""
            SELECT v.id, {DATA_DA_VIAGEM} AS data_viagem, v.origem, v.destino, v.caminhao_id, c.placa, c.modelo,
                   v.motorista_id,
                   u.nome AS motorista, v.valor_frete, v.km_final - v.km_inicial AS km,
                   COALESCE((SELECT sum(d.valor) FROM despesas d
                              WHERE d.viagem_id = v.id AND d.cancelado_em IS NULL), 0) AS despesas,
                   (SELECT sum(d.litros) FROM despesas d
                     WHERE d.viagem_id = v.id AND d.cancelado_em IS NULL AND d.litros IS NOT NULL) AS litros,
                   COALESCE((SELECT sum(r.valor) FROM recebimentos r
                              WHERE r.viagem_id = v.id AND r.cancelado_em IS NULL), 0) AS recebido
              FROM viagens v
              JOIN caminhoes c ON c.id = v.caminhao_id
              JOIN usuarios u ON u.id = v.motorista_id
             WHERE v.status = 'CONCLUIDA' AND {DATA_DA_VIAGEM} BETWEEN :de AND :ate
            """ + FILTRO_VIAGEM + " ORDER BY data_viagem DESC, v.id", f)
            .query((rs, i) -> new ViagemNoPeriodo(rs.getObject("id", UUID.class),
                rs.getObject("data_viagem", LocalDate.class), rs.getString("origem"), rs.getString("destino"),
                rs.getObject("caminhao_id", UUID.class), rs.getString("placa"), rs.getString("modelo"),
                rs.getObject("motorista_id", UUID.class), rs.getString("motorista"), rs.getBigDecimal("valor_frete"),
                rs.getBigDecimal("despesas"), rs.getBigDecimal("recebido"), (Integer) rs.getObject("km"),
                rs.getBigDecimal("litros")))
            .list();
    }

    private Caixa caixa(Filtro f) {
        BigDecimal recebido = comFiltro("""
            SELECT COALESCE(sum(r.valor), 0) FROM recebimentos r JOIN viagens v ON v.id = r.viagem_id
             WHERE r.cancelado_em IS NULL AND r.data BETWEEN :de AND :ate
            """ + FILTRO_VIAGEM, f).query(BigDecimal.class).single();
        BigDecimal pago = comFiltro("""
            SELECT COALESCE(sum(d.valor), 0) FROM despesas d JOIN viagens v ON v.id = d.viagem_id
             WHERE d.cancelado_em IS NULL AND d.data BETWEEN :de AND :ate
            """ + FILTRO_VIAGEM, f).query(BigDecimal.class).single();
        return new Caixa(recebido, pago, recebido.subtract(pago));
    }

    private BigDecimal aReceberGeral(Filtro f) {
        return comFiltro("""
            SELECT COALESCE(sum(v.valor_frete - COALESCE((SELECT sum(r.valor) FROM recebimentos r
                                     WHERE r.viagem_id = v.id AND r.cancelado_em IS NULL), 0)), 0)
              FROM viagens v
             WHERE v.status <> 'CANCELADA'
            """ + FILTRO_VIAGEM, f).query(BigDecimal.class).single();
    }

    private EmAberto emAberto(Filtro f, String status) {
        return comFiltro("""
            SELECT count(*) AS n, COALESCE(sum(v.valor_frete), 0) AS frete FROM viagens v
             WHERE v.status = :status
            """ + FILTRO_VIAGEM, f).param("status", status)
            .query((rs, i) -> new EmAberto(rs.getInt("n"), rs.getBigDecimal("frete"))).single();
    }

    private List<Categoria> porCategoria(Filtro f) {
        return comFiltro("""
            SELECT d.categoria, sum(d.valor) AS total FROM despesas d JOIN viagens v ON v.id = d.viagem_id
             WHERE d.cancelado_em IS NULL AND v.status = 'CONCLUIDA' AND {DATA_DA_VIAGEM} BETWEEN :de AND :ate
            """ + FILTRO_VIAGEM + " GROUP BY d.categoria ORDER BY total DESC, d.categoria", f)
            .query((rs, i) -> new Categoria(rs.getString("categoria"), rs.getBigDecimal("total"))).list();
    }

    // ------------------------------------------------------------------ cálculos (puros, testados à parte)

    static Resultado resultado(List<ViagemNoPeriodo> viagens) {
        BigDecimal frete = soma(viagens, ViagemNoPeriodo::frete);
        BigDecimal despesas = soma(viagens, ViagemNoPeriodo::despesas);
        BigDecimal lucro = frete.subtract(despesas);
        long km = viagens.stream().filter(v -> v.km() != null).mapToLong(ViagemNoPeriodo::km).sum();
        // Consumo só com as viagens que têm litros: misturar km de viagens sem nota de combustível daria um km/L
        // inventado (alto demais). Sem nenhuma, fica vazio ("não dá para calcular").
        List<ViagemNoPeriodo> comLitros = viagens.stream()
            .filter(v -> v.km() != null && v.km() > 0 && v.litros() != null && v.litros().signum() > 0).toList();
        BigDecimal litros = soma(comLitros, ViagemNoPeriodo::litros);
        long kmComLitros = comLitros.stream().mapToLong(ViagemNoPeriodo::km).sum();
        return new Resultado(viagens.size(), frete, despesas, lucro,
            frete.signum() > 0 ? dividir(lucro.multiply(BigDecimal.valueOf(100)), frete) : null, km,
            km > 0 ? dividir(frete, BigDecimal.valueOf(km)) : null,
            km > 0 ? dividir(despesas, BigDecimal.valueOf(km)) : null,
            litros.signum() > 0 ? dividir(BigDecimal.valueOf(kmComLitros), litros) : null);
    }

    static List<Mes> mensal(Filtro f, List<ViagemNoPeriodo> viagens) {
        Map<YearMonth, List<ViagemNoPeriodo>> porMes = new LinkedHashMap<>();
        for (YearMonth m = YearMonth.from(f.de()); !m.isAfter(YearMonth.from(f.ate())); m = m.plusMonths(1)) {
            porMes.put(m, new ArrayList<>());     // meses sem viagem aparecem com zero, não somem do gráfico
        }
        viagens.forEach(v -> porMes.get(YearMonth.from(v.dataChegada())).add(v));
        return porMes.entrySet().stream().map(e -> {
            BigDecimal frete = soma(e.getValue(), ViagemNoPeriodo::frete);
            BigDecimal despesas = soma(e.getValue(), ViagemNoPeriodo::despesas);
            return new Mes(e.getKey(), frete, despesas, frete.subtract(despesas));
        }).toList();
    }

    static List<Grupo> agrupar(List<ViagemNoPeriodo> viagens, Function<ViagemNoPeriodo, UUID> chave,
                               Function<ViagemNoPeriodo, String> nome, Function<ViagemNoPeriodo, String> detalhe) {
        Map<UUID, List<ViagemNoPeriodo>> grupos = new LinkedHashMap<>();
        viagens.forEach(v -> grupos.computeIfAbsent(chave.apply(v), k -> new ArrayList<>()).add(v));
        return grupos.values().stream()
            .map(l -> new Grupo(chave.apply(l.getFirst()), nome.apply(l.getFirst()), detalhe.apply(l.getFirst()),
                resultado(l)))
            .sorted(Comparator.comparing((Grupo g) -> g.resultado().lucro()).reversed()
                .thenComparing(Grupo::nome))
            .toList();
    }

    private static BigDecimal soma(List<ViagemNoPeriodo> l, Function<ViagemNoPeriodo, BigDecimal> campo) {
        return l.stream().map(campo).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** n ÷ d com 2 casas, meio-para-cima (o mesmo da ficha da viagem). */
    static BigDecimal dividir(BigDecimal n, BigDecimal d) {
        return n.divide(d, 2, RoundingMode.HALF_UP);
    }
}
