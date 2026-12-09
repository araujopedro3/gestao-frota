package br.com.gestaofrota.backup.ferramenta;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Execução de programas externos (pg_dump, pg_restore, rclone) com tempo limite e saída de erro resumida.
 * Senhas vão por variável de ambiente do processo filho (ex.: PGPASSWORD), nunca na linha de comando, que outros
 * processos da máquina conseguem ler.
 */
final class Processo {

    record Resultado(int codigo, String saida, String erro) {
        boolean ok() {
            return codigo == 0;
        }
    }

    private Processo() {
    }

    /**
     * @param entrada        arquivo enviado à entrada padrão (ou null)
     * @param saidaArquivo   arquivo que recebe a saída padrão, inclusive binária (ou null para devolvê-la como texto)
     */
    static Resultado executar(List<String> comando, Map<String, String> ambiente, Duration limite, Path entrada,
                              Path saidaArquivo, Path pastaTemporaria) {
        try {
            Files.createDirectories(pastaTemporaria);
            Path out = saidaArquivo != null ? saidaArquivo : Files.createTempFile(pastaTemporaria, "saida", ".tmp");
            Path err = Files.createTempFile(pastaTemporaria, "erro", ".tmp");
            try {
                var pb = new ProcessBuilder(comando).redirectOutput(out.toFile()).redirectError(err.toFile());
                pb.environment().putAll(ambiente);
                if (entrada != null) {
                    pb.redirectInput(entrada.toFile());
                }
                Process p = pb.start();
                if (!p.waitFor(limite.toMillis(), TimeUnit.MILLISECONDS)) {
                    p.destroyForcibly();
                    throw new BackupException("Tempo limite excedido ao executar " + nome(comando) + ".");
                }
                String saida = saidaArquivo != null ? "" : Files.readString(out, StandardCharsets.UTF_8);
                return new Resultado(p.exitValue(), saida, resumo(Files.readString(err, StandardCharsets.UTF_8)));
            } finally {
                if (saidaArquivo == null) {
                    Files.deleteIfExists(out);
                }
                Files.deleteIfExists(err);
            }
        } catch (IOException e) {
            throw new BackupException("Não foi possível executar " + nome(comando) + ". Verifique se está instalado.", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BackupException("Execução interrompida.");
        }
    }

    private static String nome(List<String> comando) {
        // Com prefixo (ex.: "bash pg-docker.sh pg_dump"), o programa de interesse é o primeiro pg_* ou rclone.
        // (Sem Path.of: argumentos como "remoto:pasta" não são caminhos válidos no Windows.)
        return comando.stream().map(c -> c.substring(Math.max(c.lastIndexOf('/'), c.lastIndexOf('\\')) + 1))
            .filter(c -> c.startsWith("pg_") || c.startsWith("rclone")).findFirst()
            .orElse(comando.getFirst());
    }

    /** Últimas linhas da saída de erro, sem linhas que pareçam conter credenciais. */
    static String resumo(String erro) {
        var linhas = erro.lines().filter(l -> !l.isBlank())
            .map(l -> l.matches("(?i).*(token|secret|password|senha|authorization|chave).*")
                ? "[linha omitida: possível credencial]" : l)
            .toList();
        String t = String.join(" | ", linhas.subList(Math.max(0, linhas.size() - 4), linhas.size()));
        return t.length() > 600 ? t.substring(t.length() - 600) : t;
    }
}
