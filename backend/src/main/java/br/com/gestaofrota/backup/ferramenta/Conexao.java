package br.com.gestaofrota.backup.ferramenta;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/**
 * Conexão com um PostgreSQL, usada de dois jeitos: pelo JDBC (contagens, conferências) e pelos programas pg_dump e
 * pg_restore (argumentos + PGPASSWORD/PGSSLMODE no ambiente do processo). A senha nunca aparece em toString.
 *
 * @param ssl modo do libpq: "require" no Neon (obrigatório lá), "disable" num banco local de teste
 */
record Conexao(String grupo, String host, int porta, String nome, String usuario, String senha, String ssl) {

    /** Falha com mensagem clara quando o comando precisa desta conexão e ela não foi configurada. */
    Conexao exigir() {
        if (host.isBlank() || nome.isBlank() || usuario.isBlank()) {
            String p = "BACKUP_" + grupo.toUpperCase() + "_";
            throw new BackupException("Conexão '" + grupo + "' não configurada: defina " + p + "HOST, " + p + "NOME, "
                + p + "USUARIO e " + p + "SENHA.");
        }
        return this;
    }

    Conexao comNome(String outroNome) {
        return new Conexao(grupo, host, porta, outroNome, usuario, senha, ssl);
    }

    Connection abrir() throws SQLException {
        var p = new Properties();
        p.setProperty("user", usuario);
        p.setProperty("password", senha);
        p.setProperty("sslmode", ssl);
        p.setProperty("connectTimeout", "30");
        // O Neon pode estar dormindo: a primeira conexão do dia leva alguns segundos para acordar o banco.
        p.setProperty("socketTimeout", "600");
        p.setProperty("ApplicationName", "gestao-frota-backup");
        return DriverManager.getConnection("jdbc:postgresql://" + host + ":" + porta + "/" + nome, p);
    }

    List<String> argumentosLibpq() {
        return List.of("--host", host, "--port", String.valueOf(porta), "--username", usuario, "--dbname", nome,
            "--no-password");
    }

    Map<String, String> ambienteLibpq() {
        return Map.of("PGPASSWORD", senha, "PGSSLMODE", ssl, "PGCONNECT_TIMEOUT", "30");
    }

    @Override
    public String toString() {
        return usuario + "@" + host + ":" + porta + "/" + nome;
    }
}
