package br.com.gestaofrota.backup.ferramenta;

import java.nio.file.Path;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Configuração da ferramenta, lida SÓ de variáveis de ambiente BACKUP_* (no GitHub Actions, vindas dos Secrets).
 * Não há arquivo de configuração: nada com senha fica em disco.
 *
 * <ul>
 *   <li>{@code origem}: o banco de produção (Neon), lido pelo papel só leitura {@code backup_frota}.</li>
 *   <li>{@code teste}: um PostgreSQL descartável onde o teste de restauração cria e apaga um banco temporário.</li>
 *   <li>{@code destino}: um banco VAZIO que recebe uma restauração de verdade (docs/BACKUP.md §6).</li>
 * </ul>
 *
 * <p>{@code anexosRemoto}/{@code anexosPasta}: de onde a cópia dos anexos (10.8b, D-058) lê os arquivos. É o Drive da
 * conta A, acessado com as MESMAS credenciais do servidor: com o escopo drive.file, só o cliente OAuth que criou os
 * arquivos consegue vê-los.
 */
public record ConfigBackup(
    Conexao origem, Conexao teste, Conexao destino,
    Path pgBin, List<String> pgPrefixo,
    String rclone, Path rcloneConfig, String remoto, String remotoPasta,
    String anexosRemoto, String anexosPasta,
    String chaveTexto, Path chaveArquivo, Path trabalho, Path registros,
    int manterDiarios, int manterSemanais, int manterMensais,
    ZoneId fuso, int tentativas, boolean registrarEstado) {

    public static ConfigBackup carregar(Map<String, String> ambiente) {
        var l = new Leitor(ambiente);
        return new ConfigBackup(
            l.conexao("origem", "require"), l.conexao("teste", "disable"), l.conexao("destino", "require"),
            l.caminhoOpcional("pg.bin"), l.lista("pg.prefixo"),
            l.texto("rclone.executavel", "rclone"), l.caminhoOpcional("rclone.config"),
            l.texto("remoto", "drive_backup"), l.texto("remoto.pasta", "BACKUPS/gestao-frota"),
            // Pasta dos anexos no Drive da conta A (10.8b): o mesmo nome de GoogleDrive.PASTA, repetido aqui
            // porque a ferramenta de backup não depende do módulo de anexos.
            l.texto("anexos.remoto", "drive_anexos"), l.texto("anexos.pasta", "Gestão de Frota - anexos"),
            l.texto("chave", ""), l.caminhoOpcional("chave.arquivo"),
            l.caminho("trabalho.diretorio", "backup-trabalho"), l.caminhoOpcional("registros.diretorio"),
            l.inteiro("retencao.diarios", 7), l.inteiro("retencao.semanais", 4), l.inteiro("retencao.mensais", 6),
            ZoneId.of(l.texto("fuso", "America/Sao_Paulo")), Math.max(1, l.inteiro("tentativas", 3)),
            Boolean.parseBoolean(l.texto("registrar.estado", "true")));
    }

    /** A chave vem do Secret (BACKUP_CHAVE) ou, numa máquina local, de um arquivo (BACKUP_CHAVE_ARQUIVO). */
    Chave chave() {
        if (!chaveTexto.isBlank()) {
            return Chave.deTexto(chaveTexto);
        }
        if (chaveArquivo != null) {
            return Chave.ler(chaveArquivo);
        }
        throw new BackupException("Chave de backup não configurada: defina BACKUP_CHAVE (Secret do GitHub) ou "
            + "BACKUP_CHAVE_ARQUIVO. Para criar uma: gerar-chave.");
    }

    /** Raiz remota: remoto:pasta (ex.: drive_backup:BACKUPS/gestao-frota). */
    String raizRemota() {
        return remoto + ":" + remotoPasta;
    }

    /** Sem senhas, para registros e diagnóstico. */
    @Override
    public String toString() {
        return "ConfigBackup[origem=%s, remoto=%s, trabalho=%s]".formatted(origem, raizRemota(), trabalho);
    }

    private record Leitor(Map<String, String> ambiente) {

        String texto(String chave, String padrao) {
            String v = ambiente.get("BACKUP_" + chave.toUpperCase(Locale.ROOT).replace('.', '_').replace('-', '_'));
            return v == null || v.isBlank() ? padrao : v.strip();
        }

        int inteiro(String chave, int padrao) {
            try {
                return Integer.parseInt(texto(chave, String.valueOf(padrao)));
            } catch (NumberFormatException e) {
                throw new BackupException("Valor inválido em BACKUP_" + chave.toUpperCase(Locale.ROOT) + ".");
            }
        }

        Path caminho(String chave, String padrao) {
            return Path.of(texto(chave, padrao)).toAbsolutePath();
        }

        Path caminhoOpcional(String chave) {
            String v = texto(chave, "");
            return v.isEmpty() ? null : Path.of(v).toAbsolutePath();
        }

        /** Lista separada por "|" (ex.: um prefixo de comando; caminhos do Windows podem ter espaços). */
        List<String> lista(String chave) {
            String v = texto(chave, "");
            return v.isEmpty() ? List.of() : Arrays.stream(v.split("\\|")).map(String::strip).toList();
        }

        Conexao conexao(String grupo, String sslPadrao) {
            return new Conexao(grupo, texto(grupo + ".host", ""), inteiro(grupo + ".porta", 5432),
                texto(grupo + ".nome", ""), texto(grupo + ".usuario", ""), texto(grupo + ".senha", ""),
                texto(grupo + ".ssl", sslPadrao));
        }
    }
}
