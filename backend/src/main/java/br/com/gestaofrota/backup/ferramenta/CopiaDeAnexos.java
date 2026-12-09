package br.com.gestaofrota.backup.ferramenta;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Cópia dos anexos de comprovantes para o Drive do backup (etapa 10.8b, D-058).
 *
 * <p>Lê a pasta dos anexos no Drive da conta A e copia para {@code <raiz do backup>/Anexos}, no Drive da conta B,
 * só os arquivos que ainda não estão lá. Cada arquivo vai cifrado com a mesma chave e o mesmo formato do backup do
 * banco ({@link Cripto}), com o nome original mais {@code .cifrado}:
 * <ul>
 *   <li>antes do envio, é decifrado de volta no próprio computador e comparado com o original;</li>
 *   <li>sobe primeiro como {@code .parcial} e só ganha o nome final depois que o MD5 calculado pelo Drive confere;</li>
 *   <li>nada é apagado no destino (um anexo removido no sistema continua no Drive A e no backup), exceto restos
 *       {@code .parcial} de uma execução interrompida.</li>
 * </ul>
 *
 * <p>O banco guarda os dados de cada anexo (tabela {@code anexos}, no backup do banco); esta cópia guarda os
 * arquivos. Os nomes levam o ID do anexo, então dá para casar um com o outro.
 */
public class CopiaDeAnexos {

    static final String PASTA = "Anexos";
    static final String SUFIXO = ".cifrado";

    public record Resultado(int naOrigem, int jaCopiados, int copiados) {
    }

    private final ConfigBackup cfg;
    private final Registro registro;
    private final Rclone rclone;

    public CopiaDeAnexos(ConfigBackup cfg, Clock relogio) {
        this.cfg = cfg;
        this.registro = new Registro(cfg, relogio.withZone(cfg.fuso()));
        this.rclone = new Rclone(cfg, registro);
    }

    private String origem() {
        return cfg.anexosRemoto() + ":" + cfg.anexosPasta();
    }

    public Resultado copiar() {
        Chave chave = cfg.chave();
        Path tmp = cfg.trabalho().resolve("anexos-" + registro.execucao);
        String destino = rclone.caminho(PASTA);
        try {
            Files.createDirectories(tmp);
            Permissoes.restringir(tmp);
            rclone.criarPasta(destino);

            List<Rclone.Arquivo> naOrigem = rclone.listar(origem());
            Set<String> noDestino = new HashSet<>();
            for (Rclone.Arquivo a : rclone.listar(destino)) {
                if (a.nome().endsWith(Retencao.SUFIXO_PARCIAL)) {
                    rclone.apagar(destino + "/" + a.nome());
                    registro.evento("anexo-incompleto-removido", true, Map.of("arquivo", a.nome()));
                } else {
                    noDestino.add(a.nome());
                }
            }

            int copiados = 0;
            int ja = 0;
            for (Rclone.Arquivo a : naOrigem) {
                String nome = a.nome() + SUFIXO;
                if (noDestino.contains(nome)) {
                    ja++;
                    continue;
                }
                copiarUm(chave, a.nome(), nome, destino, tmp);
                copiados++;
            }
            var r = new Resultado(naOrigem.size(), ja, copiados);
            registro.evento("anexos-copiados", true,
                Map.of("naOrigem", r.naOrigem(), "jaCopiados", r.jaCopiados(), "copiados", r.copiados()));
            return r;
        } catch (IOException e) {
            registro.evento("anexos-copiados", false, Map.of("erro", e.getMessage()));
            throw new BackupException("Falha ao copiar os anexos: " + e.getMessage(), e);
        } catch (BackupException e) {
            registro.evento("anexos-copiados", false, Map.of("erro", e.getMessage()));
            throw e;
        } finally {
            ServicoBackup.apagarPasta(tmp);
        }
    }

    private void copiarUm(Chave chave, String original, String nome, String destino, Path tmp) throws IOException {
        Path baixado = tmp.resolve("original");
        Path cifrado = tmp.resolve("cifrado");
        Path conferencia = tmp.resolve("conferencia");
        try {
            rclone.baixar(origem() + "/" + original, baixado);
            Cripto.cifrarArquivo(chave, baixado, cifrado);
            Cripto.decifrarArquivo(chave, cifrado, conferencia);
            if (!Pacote.sha256(conferencia).equals(Pacote.sha256(baixado))) {
                throw new BackupException("A decifragem de conferência não reproduziu o anexo " + original + ".");
            }
            String md5 = Pacote.md5(cifrado);
            String parcial = nome + Retencao.SUFIXO_PARCIAL;
            rclone.enviar(cifrado, destino + "/" + parcial);
            if (!md5.equals(rclone.md5(destino, parcial))) {
                throw new BackupException("O anexo enviado não confere (hash diferente): " + original);
            }
            rclone.mover(destino + "/" + parcial, destino + "/" + nome);
            if (!md5.equals(rclone.md5(destino, nome))) {
                throw new BackupException("O anexo no destino final não confere: " + original);
            }
            registro.evento("anexo-copiado", true, Map.of("arquivo", original, "bytes", Files.size(baixado)));
        } finally {
            Files.deleteIfExists(baixado);
            Files.deleteIfExists(cifrado);
            Files.deleteIfExists(conferencia);
        }
    }

    /**
     * Recuperação: baixa e decifra todos os anexos do backup para uma pasta do computador (os que já estão lá são
     * pulados). Recolocar os arquivos num Drive novo e atualizar os IDs no banco NÃO é automático (D-058).
     */
    public int baixarTodos(Path pastaLocal) {
        Chave chave = cfg.chave();
        Path tmp = cfg.trabalho().resolve("anexos-" + registro.execucao);
        String origem = rclone.caminho(PASTA);
        try {
            Path pasta = pastaLocal.toAbsolutePath().normalize();
            Files.createDirectories(pasta);
            Files.createDirectories(tmp);
            Permissoes.restringir(tmp);
            int n = 0;
            for (Rclone.Arquivo a : rclone.listar(origem)) {
                if (!a.nome().endsWith(SUFIXO)) {
                    continue;
                }
                String original = a.nome().substring(0, a.nome().length() - SUFIXO.length());
                Path alvo = pasta.resolve(original).normalize();
                if (!pasta.equals(alvo.getParent())) {
                    throw new BackupException("Nome de anexo inesperado no backup: " + a.nome());
                }
                if (Files.exists(alvo)) {
                    continue;
                }
                Path baixado = tmp.resolve("baixado");
                rclone.baixar(origem + "/" + a.nome(), baixado);
                Path parcial = pasta.resolve(original + Retencao.SUFIXO_PARCIAL);
                try {
                    Cripto.decifrarArquivo(chave, baixado, parcial);
                } catch (IOException | RuntimeException e) {
                    Files.deleteIfExists(parcial);
                    throw e;
                }
                Files.move(parcial, alvo);
                Files.delete(baixado);
                n++;
            }
            registro.evento("anexos-baixados", true, Map.of("arquivos", n));
            return n;
        } catch (IOException e) {
            throw new BackupException("Falha ao baixar os anexos: " + e.getMessage(), e);
        } finally {
            ServicoBackup.apagarPasta(tmp);
        }
    }
}
