package br.com.gestaofrota.backup.ferramenta;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * "Impressão digital" do banco, tirada no MESMO instantâneo que o pg_dump exporta e gravada no manifesto. Depois de
 * restaurar, a ferramenta tira outra impressão do banco restaurado e exige que as duas sejam iguais. Assim, "o
 * arquivo foi enviado ao Drive" nunca basta: o backup só vale se devolver os mesmos dados.
 *
 * @param linhas linhas por tabela (contagem exata)
 * @param somas  totais do negócio que não podem mudar: soma das despesas válidas, dos recebimentos válidos, totais
 *               de cada viagem (resumidos num hash), maior seq das alterações e o histórico do Flyway
 */
record Impressao(Map<String, Long> linhas, Map<String, String> somas) {

    /** Tabelas cujos DADOS ficam fora do backup (a estrutura vai): sessões e tentativas de login (D-039). */
    static final Set<String> SEM_DADOS = Set.of("sessoes", "tentativas_login");

    private static final Map<String, String> SOMAS = new LinkedHashMap<>();

    static {
        SOMAS.put("despesas validas", "SELECT count(*) || ' / ' || COALESCE(sum(valor), 0) FROM despesas "
            + "WHERE cancelado_em IS NULL");
        SOMAS.put("recebimentos validos", "SELECT count(*) || ' / ' || COALESCE(sum(valor), 0) FROM recebimentos "
            + "WHERE cancelado_em IS NULL");
        SOMAS.put("totais por viagem", """
            SELECT md5(COALESCE(string_agg(v.id || ':' || v.status || ':' || v.valor_frete || ':'
                   || COALESCE(d.total, 0) || ':' || COALESCE(r.total, 0), ',' ORDER BY v.id), ''))
            FROM viagens v
            LEFT JOIN (SELECT viagem_id, sum(valor) AS total FROM despesas WHERE cancelado_em IS NULL
                       GROUP BY viagem_id) d ON d.viagem_id = v.id
            LEFT JOIN (SELECT viagem_id, sum(valor) AS total FROM recebimentos WHERE cancelado_em IS NULL
                       GROUP BY viagem_id) r ON r.viagem_id = v.id""");
        SOMAS.put("maior seq das alteracoes", "SELECT COALESCE(max(seq), 0) FROM alteracoes");
        SOMAS.put("historico do flyway", "SELECT string_agg(COALESCE(version, '-') || ':' || success, ',' "
            + "ORDER BY installed_rank) FROM flyway_schema_history");
    }

    /**
     * Regras de consistência conferidas no banco restaurado. Cada consulta devolve quantas linhas violam a regra
     * (precisa ser 0).
     */
    static final Map<String, String> REGRAS = new LinkedHashMap<>();

    static {
        REGRAS.put("todas as migrações aplicadas com sucesso",
            "SELECT count(*) FROM flyway_schema_history WHERE NOT success");
        REGRAS.put("nenhuma viagem concluída sem KM inicial e final",
            "SELECT count(*) FROM viagens WHERE status = 'CONCLUIDA' AND (km_inicial IS NULL OR km_final IS NULL)");
        REGRAS.put("sequência das alterações à frente do maior seq (não repete números)",
            "SELECT count(*) FROM alteracoes_seq WHERE last_value < (SELECT COALESCE(max(seq), 0) FROM alteracoes)");
        REGRAS.put("uma única linha de configuração do sistema", "SELECT abs(count(*) - 1) FROM sistema");
    }

    static Impressao tirar(Connection c) throws SQLException {
        var linhas = new LinkedHashMap<String, Long>();
        for (String t : tabelas(c)) {
            linhas.put(t, numero(c, "SELECT count(*) FROM public.\"" + t.replace("\"", "\"\"") + "\""));
        }
        var somas = new LinkedHashMap<String, String>();
        for (var s : SOMAS.entrySet()) {
            somas.put(s.getKey(), texto(c, s.getValue()));
        }
        return new Impressao(linhas, somas);
    }

    /** Diferenças entre o que o manifesto prometeu e o que o banco restaurado tem. Vazia = tudo igual. */
    List<String> diferencas(Impressao restaurada) {
        var d = new ArrayList<String>();
        for (var e : linhas.entrySet()) {
            Long r = restaurada.linhas().get(e.getKey());
            long esperado = SEM_DADOS.contains(e.getKey()) ? 0 : e.getValue();
            if (r == null) {
                d.add("tabela ausente: " + e.getKey());
            } else if (r != esperado) {
                d.add("tabela " + e.getKey() + ": " + esperado + " linhas no backup, " + r + " restauradas");
            }
        }
        for (var e : somas.entrySet()) {
            String r = restaurada.somas().get(e.getKey());
            if (!e.getValue().equals(r)) {
                d.add(e.getKey() + ": \"" + e.getValue() + "\" no backup, \"" + r + "\" restaurado");
            }
        }
        return d;
    }

    long totalDeLinhas() {
        return linhas.entrySet().stream().filter(e -> !SEM_DADOS.contains(e.getKey())).mapToLong(Map.Entry::getValue)
            .sum();
    }

    /** Tabelas do esquema public pelo catálogo: o papel só leitura enxerga todas por pg_read_all_data. */
    static List<String> tabelas(Connection c) throws SQLException {
        var r = new ArrayList<String>();
        try (Statement s = c.createStatement(); ResultSet rs = s.executeQuery("""
            SELECT c.relname FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
            WHERE n.nspname = 'public' AND c.relkind IN ('r', 'p') ORDER BY c.relname""")) {
            while (rs.next()) {
                r.add(rs.getString(1));
            }
        }
        return r;
    }

    static long numero(Connection c, String sql) throws SQLException {
        try (Statement s = c.createStatement(); ResultSet rs = s.executeQuery(sql)) {
            rs.next();
            return rs.getLong(1);
        }
    }

    static String texto(Connection c, String sql) throws SQLException {
        try (Statement s = c.createStatement(); ResultSet rs = s.executeQuery(sql)) {
            rs.next();
            return rs.getString(1);
        }
    }
}
