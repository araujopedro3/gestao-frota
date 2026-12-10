package br.com.gestaofrota.backup.ferramenta;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * pg_dump e pg_restore (versão 18, a mesma do Neon) mais o JDBC para conferências.
 *
 * <p>Consistência: a ferramenta abre uma transação REPEATABLE READ, exporta o instantâneo dela
 * ({@code pg_export_snapshot}) e o pg_dump lê exatamente esse instantâneo ({@code --snapshot}). A impressão digital
 * é tirada na mesma transação: o que o manifesto promete é, linha por linha, o que está no arquivo, mesmo com o
 * sistema recebendo lançamentos durante o backup. Exige a conexão DIRETA do Neon (sem "-pooler" no host), porque o
 * pooler não mantém a transação aberta entre comandos.
 */
class Postgres {

    record Exportacao(Impressao impressao, String versaoServidor) {
    }

    private final ConfigBackup cfg;

    Postgres(ConfigBackup cfg) {
        this.cfg = cfg;
    }

    private List<String> comando(String programa, Conexao conexao, String... args) {
        var cmd = new ArrayList<>(cfg.pgPrefixo());
        cmd.add(cfg.pgBin() == null ? programa : cfg.pgBin().resolve(programa).toString());
        if (conexao != null) {
            cmd.addAll(conexao.argumentosLibpq());
        }
        cmd.addAll(List.of(args));
        return cmd;
    }

    private Path tmp() {
        return cfg.trabalho().resolve("tmp");
    }

    String versaoPgDump() {
        var r = Processo.executar(comando("pg_dump", null, "--version"), Map.of(), Duration.ofMinutes(2), null,
            null, tmp());
        if (!r.ok()) {
            throw new BackupException("O pg_dump não pôde ser executado: " + r.erro());
        }
        return r.saida().strip();
    }

    String versaoServidor(Conexao c) {
        try (Connection con = c.abrir()) {
            return Impressao.texto(con, "SHOW server_version");
        } catch (SQLException e) {
            throw erroBanco("Não foi possível conectar ao banco " + c, e);
        }
    }

    /** Exporta a origem no formato custom do pg_dump (já comprimido) e devolve a impressão do mesmo instantâneo. */
    Exportacao exportar(Path destino) {
        Conexao o = cfg.origem().exigir();
        try (Connection con = o.abrir()) {
            con.setAutoCommit(false);
            con.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            con.setReadOnly(true);
            String snapshot = Impressao.texto(con, "SELECT pg_export_snapshot()");
            var args = new ArrayList<>(List.of("--format=custom", "--compress=6", "--snapshot=" + snapshot));
            for (String t : Impressao.SEM_DADOS) {
                args.add("--exclude-table-data=public." + t);
            }
            var r = Processo.executar(comando("pg_dump", o, args.toArray(String[]::new)), o.ambienteLibpq(),
                Duration.ofHours(1), null, destino, tmp());
            if (!r.ok()) {
                throw new BackupException("pg_dump falhou (código " + r.codigo() + "): " + r.erro());
            }
            Impressao impressao = Impressao.tirar(con);
            String versao = Impressao.texto(con, "SHOW server_version");
            con.rollback();
            return new Exportacao(impressao, versao);
        } catch (SQLException e) {
            throw erroBanco("Falha ao ler o banco de origem", e);
        }
    }

    /** Confere que o arquivo é um dump completo e legível (o pg_restore lê o índice inteiro do arquivo). */
    int conferirArquivo(Path dump) {
        var r = Processo.executar(comando("pg_restore", null, "--list"), Map.of(), Duration.ofMinutes(10), dump,
            null, tmp());
        if (!r.ok()) {
            throw new BackupException("O arquivo do banco está incompleto ou corrompido: " + r.erro());
        }
        long entradas = r.saida().lines().filter(l -> !l.isBlank() && !l.startsWith(";")).count();
        if (entradas == 0) {
            throw new BackupException("O arquivo do banco não tem nenhum objeto.");
        }
        return (int) entradas;
    }

    /**
     * Restaura num banco VAZIO, numa única transação: se algo falhar, o banco fica como estava (vazio).
     * --no-owner e --no-privileges: os objetos passam a pertencer a quem restaura (os papéis do Neon de origem
     * podem não existir no destino).
     */
    void restaurar(Conexao destino, Path dump) {
        var r = Processo.executar(comando("pg_restore", destino, "--no-owner", "--no-privileges", "--exit-on-error",
            "--single-transaction"), destino.ambienteLibpq(), Duration.ofHours(1), dump, null, tmp());
        if (!r.ok()) {
            throw new BackupException("pg_restore falhou (código " + r.codigo() + "): " + r.erro());
        }
    }

    long tabelasNoPublic(Conexao c) {
        try (Connection con = c.abrir()) {
            return Impressao.tabelas(con).size();
        } catch (SQLException e) {
            throw erroBanco("Não foi possível conectar ao banco " + c, e);
        }
    }

    /** Executa comandos fora de transação (ex.: CREATE DATABASE) no banco de manutenção da conexão. */
    void executar(Conexao c, String sql) {
        try (Connection con = c.abrir(); Statement s = con.createStatement()) {
            s.execute(sql);
        } catch (SQLException e) {
            throw erroBanco("Falha no banco " + c, e);
        }
    }

    static BackupException erroBanco(String contexto, SQLException e) {
        // A mensagem do driver não traz a senha; o SQLState ajuda no diagnóstico (ex.: 28P01 = senha errada).
        return new BackupException(contexto + ": " + e.getMessage() + " (SQLState " + e.getSQLState() + ")", e);
    }
}
