package br.com.gestaofrota.backup.ferramenta;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Set;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Operações no Google Drive (conta B) por meio do rclone. O "remote" é configurado fora do sistema: no GitHub
 * Actions, por variáveis RCLONE_CONFIG_DRIVE_BACKUP_* vindas dos Secrets, sem arquivo em disco.
 */
class Rclone {

    record Arquivo(String nome, long tamanho) {
    }

    /** Códigos do rclone tratados como falha temporária: 1 erro geral, 5 temporário, 6 erro menos grave. */
    private static final Set<Integer> TEMPORARIOS = Set.of(1, 5, 6);

    private final ConfigBackup cfg;
    private final JsonMapper json = JsonMapper.builder().build();
    private final Registro registro;

    Rclone(ConfigBackup cfg, Registro registro) {
        this.cfg = cfg;
        this.registro = registro;
    }

    String caminho(String... partes) {
        return cfg.raizRemota() + "/" + String.join("/", partes);
    }

    private Processo.Resultado rodar(Duration limite, boolean repetir, String... args) {
        var cmd = new ArrayList<>(List.of(cfg.rclone()));
        if (cfg.rcloneConfig() != null) {
            cmd.addAll(List.of("--config", cfg.rcloneConfig().toString()));
        }
        cmd.addAll(List.of("--retries", "3", "--low-level-retries", "10", "--stats", "0", "--log-level", "ERROR"));
        cmd.addAll(List.of(args));
        for (int tentativa = 1; ; tentativa++) {
            var r = Processo.executar(cmd, Map.of(), limite, null, null, cfg.trabalho().resolve("tmp"));
            if (r.ok() || !repetir || !TEMPORARIOS.contains(r.codigo()) || tentativa >= cfg.tentativas()) {
                return r;
            }
            registro.evento("rclone-nova-tentativa", true,
                Map.of("comando", args[0], "tentativa", tentativa, "codigo", r.codigo()));
            dormir(Duration.ofSeconds(5L * tentativa * tentativa));
        }
    }

    private Processo.Resultado exigir(Duration limite, String... args) {
        var r = rodar(limite, true, args);
        if (!r.ok()) {
            throw new BackupException("rclone " + args[0] + " falhou (código " + r.codigo() + "): " + r.erro());
        }
        return r;
    }

    String versao() {
        var r = rodar(Duration.ofSeconds(30), false, "version");
        if (!r.ok()) {
            throw new BackupException("O rclone não pôde ser executado: " + r.erro());
        }
        return r.saida().lines().findFirst().orElse("?").strip();
    }

    /** Também comprova que a autenticação está válida (o Google Drive exige token para responder). */
    OptionalLong espacoLivre() {
        var r = rodar(Duration.ofMinutes(2), true, "about", cfg.remoto() + ":", "--json");
        if (!r.ok()) {
            throw new BackupException("Sem acesso ao armazenamento externo (autenticação ou conexão): " + r.erro());
        }
        try {
            JsonNode n = json.readTree(r.saida());
            return n.hasNonNull("free") ? OptionalLong.of(n.get("free").asLong()) : OptionalLong.empty();
        } catch (RuntimeException e) {
            return OptionalLong.empty();
        }
    }

    void criarPasta(String caminho) {
        exigir(Duration.ofMinutes(2), "mkdir", caminho);
    }

    List<Arquivo> listar(String pasta) {
        var r = rodar(Duration.ofMinutes(5), true, "lsjson", pasta, "--files-only");
        if (r.codigo() == 3) {
            return List.of(); // pasta inexistente
        }
        if (!r.ok()) {
            throw new BackupException("Não foi possível listar " + pasta + ": " + r.erro());
        }
        try {
            var lista = new ArrayList<Arquivo>();
            for (JsonNode n : json.readTree(r.saida())) {
                lista.add(new Arquivo(n.get("Name").asString(), n.get("Size").asLong()));
            }
            return lista;
        } catch (RuntimeException e) {
            throw new BackupException("Resposta inesperada do rclone ao listar " + pasta + ".");
        }
    }

    /** Hash MD5 calculado pelo armazenamento (o Google Drive guarda o MD5 de cada arquivo). */
    String md5(String pasta, String nome) {
        var r = exigir(Duration.ofMinutes(5), "lsjson", pasta + "/" + nome, "--files-only", "--hash",
            "--hash-type", "md5");
        try {
            for (JsonNode n : json.readTree(r.saida())) {
                if (n.get("Name").asString().equals(nome) && n.path("Hashes").hasNonNull("md5")) {
                    return n.get("Hashes").get("md5").asString().toLowerCase();
                }
            }
        } catch (RuntimeException e) {
            throw new BackupException("Resposta inesperada do rclone ao conferir " + nome + ".");
        }
        throw new BackupException("Arquivo não encontrado ou sem hash no armazenamento externo: " + nome);
    }

    void enviar(Path local, String destino) {
        exigir(Duration.ofHours(2), "copyto", local.toString(), destino);
    }

    void baixar(String origem, Path local) {
        exigir(Duration.ofHours(2), "copyto", origem, local.toString());
    }

    void mover(String origem, String destino) {
        exigir(Duration.ofMinutes(10), "moveto", origem, destino);
    }

    /** Cópia dentro do armazenamento (no Google Drive, sem baixar e reenviar). */
    void copiarNoRemoto(String origem, String destino) {
        exigir(Duration.ofHours(1), "copyto", origem, destino);
    }

    void apagar(String caminho) {
        exigir(Duration.ofMinutes(5), "deletefile", caminho);
    }

    private static void dormir(Duration d) {
        try {
            Thread.sleep(d.toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
