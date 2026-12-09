package br.com.gestaofrota.backup.ferramenta;

import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;

/**
 * Ferramenta de linha de comando (não sobe o sistema web). Roda com o mesmo .jar do sistema:
 * <pre>
 * java -cp gestao-frota.jar -Dloader.main=br.com.gestaofrota.backup.ferramenta.FerramentaBackup \
 *      org.springframework.boot.loader.launch.PropertiesLauncher executar
 * </pre>
 * Toda a configuração vem de variáveis BACKUP_* (docs/BACKUP.md §3). Códigos de saída: 0 sucesso, 1 falha,
 * 2 uso incorreto.
 */
public final class FerramentaBackup {

    private static final String AJUDA = """
        Uso: <comando> [opções]        (configuração pelas variáveis BACKUP_*; veja docs/BACKUP.md)
          gerar-chave --arquivo CAMINHO   cria uma chave nova num arquivo (nunca substitui um existente)
          verificar                       confere chave, rclone, acesso ao Drive, pg_dump e banco de origem
          executar                        faz o backup completo agora
          listar                          lista os backups no Google Drive
          copiar-anexos                   copia para o Drive do backup, cifrados, os anexos que ainda não estão lá
          baixar-anexos --pasta CAMINHO   baixa e decifra os anexos do backup para uma pasta do computador
          testar-restauracao [--backup NOME|mais-recente|arquivo.fbk]
                                          restaura num banco temporário, confere e apaga
          restaurar --backup NOME|mais-recente|arquivo.fbk --confirmar NOME_DO_BANCO_DESTINO
                                          restauração real num banco VAZIO (BACKUP_DESTINO_*)
        """;

    private FerramentaBackup() {
    }

    public static void main(String[] args) {
        System.exit(executar(args, System.getenv(), Clock.systemUTC()));
    }

    static int executar(String[] args, Map<String, String> ambiente, Clock relogio) {
        if (args.length == 0 || args[0].equals("ajuda")) {
            System.out.println(AJUDA);
            return args.length == 0 ? 2 : 0;
        }
        try {
            var cfg = ConfigBackup.carregar(ambiente);
            return switch (args[0]) {
                case "gerar-chave" -> {
                    String arquivo = opcao(args, "--arquivo");
                    if (arquivo == null) {
                        throw new BackupException("Informe --arquivo CAMINHO (fora do repositório).");
                    }
                    Chave.gerar().salvar(Path.of(arquivo));
                    System.out.println("Chave criada em " + arquivo + " (identificador "
                        + Chave.ler(Path.of(arquivo)).identificador() + ").");
                    System.out.println("AGORA: copie o conteúdo do arquivo para o Secret BACKUP_CHAVE do GitHub, guarde "
                        + "uma cópia no gerenciador de senhas e outra impressa. Sem ela os backups não podem ser lidos.");
                    yield 0;
                }
                case "verificar" -> {
                    var reg = new Registro(cfg, relogio);
                    for (var i : Verificacao.executar(cfg, new Rclone(cfg, reg), new Postgres(cfg))) {
                        System.out.println("OK  " + i.nome() + ": " + i.resultado());
                    }
                    yield 0;
                }
                case "executar" -> {
                    var r = new ServicoBackup(cfg, relogio).executar();
                    System.out.println((r.sucesso() ? "SUCESSO: " : "FALHA: ") + r.mensagem());
                    yield r.sucesso() ? 0 : 1;
                }
                case "listar" -> {
                    for (var d : new ServicoRestauracao(cfg, relogio).listar()) {
                        System.out.printf("%-9s %s  %,d bytes%n", d.pasta(), d.nome(), d.bytes());
                    }
                    yield 0;
                }
                case "copiar-anexos" -> {
                    var r = new CopiaDeAnexos(cfg, relogio).copiar();
                    System.out.printf("SUCESSO: %d anexos na origem, %d já estavam no backup, %d copiados agora.%n",
                        r.naOrigem(), r.jaCopiados(), r.copiados());
                    yield 0;
                }
                case "baixar-anexos" -> {
                    String pasta = opcao(args, "--pasta");
                    if (pasta == null) {
                        throw new BackupException("Informe --pasta CAMINHO (fora do repositório).");
                    }
                    int n = new CopiaDeAnexos(cfg, relogio).baixarTodos(Path.of(pasta));
                    System.out.println("SUCESSO: " + n + " anexos baixados e decifrados em " + pasta + ".");
                    yield 0;
                }
                case "testar-restauracao" ->
                    imprimir(new ServicoRestauracao(cfg, relogio).testar(opcao(args, "--backup")));
                case "restaurar" -> {
                    String nome = opcao(args, "--backup");
                    if (nome == null) {
                        throw new BackupException("Informe --backup NOME (ou mais-recente). Veja os disponíveis com: "
                            + "listar");
                    }
                    yield imprimir(new ServicoRestauracao(cfg, relogio).restaurar(nome, opcao(args, "--confirmar")));
                }
                default -> {
                    System.out.println("Comando desconhecido: " + args[0] + "\n" + AJUDA);
                    yield 2;
                }
            };
        } catch (BackupException e) {
            System.err.println("ERRO: " + e.getMessage());
            return 1;
        }
    }

    private static int imprimir(ServicoRestauracao.Relatorio r) {
        r.verificacoes().forEach(v -> System.out.println("  - " + v));
        System.out.println((r.sucesso() ? "SUCESSO: " : "FALHA: ") + "backup " + r.backup());
        return r.sucesso() ? 0 : 1;
    }

    private static String opcao(String[] args, String nome) {
        List<String> l = List.of(args);
        int i = l.indexOf(nome);
        return i >= 0 && i + 1 < l.size() ? l.get(i + 1) : null;
    }
}
