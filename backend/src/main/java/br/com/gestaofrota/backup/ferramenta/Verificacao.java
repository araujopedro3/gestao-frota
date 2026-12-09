package br.com.gestaofrota.backup.ferramenta;

import java.util.ArrayList;
import java.util.List;

/** Diagnóstico do ambiente: para na primeira verificação que falhar, com mensagem clara. */
final class Verificacao {

    record Item(String nome, String resultado) {
    }

    private Verificacao() {
    }

    static List<Item> executar(ConfigBackup cfg, Rclone rclone, Postgres pg) {
        var itens = new ArrayList<Item>();
        if (cfg.origem().host().contains("-pooler")) {
            throw new BackupException("Use a conexão DIRETA do Neon (host sem \"-pooler\"): o instantâneo do backup "
                + "precisa de uma transação aberta, que o pooler não mantém.");
        }
        itens.add(new Item("chave", "identificador " + cfg.chave().identificador()));
        itens.add(new Item("rclone", rclone.versao()));
        var livre = rclone.espacoLivre();
        itens.add(new Item("autenticacao", "válida" + (livre.isPresent()
            ? " (livre: " + (livre.getAsLong() >> 20) + " MB)" : "")));
        rclone.criarPasta(cfg.raizRemota());
        rclone.listar(cfg.raizRemota());
        itens.add(new Item("destino", cfg.raizRemota() + " acessível"));
        String pgDump = pg.versaoPgDump();
        itens.add(new Item("pg_dump", pgDump));
        String servidor = pg.versaoServidor(cfg.origem().exigir());
        itens.add(new Item("banco", "PostgreSQL " + servidor + " (" + cfg.origem() + ")"));
        int principalPgDump = versaoPrincipal(pgDump);
        int principalServidor = versaoPrincipal(servidor);
        if (principalPgDump < principalServidor) {
            throw new BackupException("pg_dump " + principalPgDump + " é mais antigo que o servidor "
                + principalServidor + ": instale o cliente do PostgreSQL " + principalServidor + ".");
        }
        return itens;
    }

    /** "pg_dump (PostgreSQL) 17.6" → 17; "17.6 (Debian ...)" → 17. */
    static int versaoPrincipal(String texto) {
        var m = java.util.regex.Pattern.compile("(\\d+)(\\.\\d+)?").matcher(texto);
        if (!m.find()) {
            throw new BackupException("Versão não reconhecida: " + texto);
        }
        return Integer.parseInt(m.group(1));
    }
}
