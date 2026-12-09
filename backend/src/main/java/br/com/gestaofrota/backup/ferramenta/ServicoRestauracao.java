package br.com.gestaofrota.backup.ferramenta;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Restauração a partir do Google Drive. Duas formas:
 * <ul>
 *   <li>{@link #testar}: restaura num banco TEMPORÁRIO, confere tudo e apaga (teste mensal; não toca na produção).</li>
 *   <li>{@link #restaurar}: restaura de verdade num banco VAZIO (D-040). A ferramenta nunca apaga nem sobrescreve
 *       um banco com dados: o banco antigo continua intacto até o dono trocar o endereço no Render.</li>
 * </ul>
 * Nas duas, o banco restaurado recebe uma nova época de sincronização: os aparelhos percebem que o servidor voltou
 * no tempo, baixam tudo de novo e reenviam as operações dos últimos 7 dias (docs/SINCRONIZACAO.md §4.4).
 */
public class ServicoRestauracao {

    public record Disponivel(String pasta, String nome, long bytes) {
    }

    public record Relatorio(boolean sucesso, String backup, List<String> verificacoes) {
    }

    private final ConfigBackup cfg;
    private final Clock relogio;
    private final Registro registro;
    private final Rclone rclone;
    private final Postgres pg;

    public ServicoRestauracao(ConfigBackup cfg, Clock relogio) {
        this.cfg = cfg;
        this.relogio = relogio.withZone(cfg.fuso());
        this.registro = new Registro(cfg, this.relogio);
        this.rclone = new Rclone(cfg, registro);
        this.pg = new Postgres(cfg);
    }

    public List<Disponivel> listar() {
        var lista = new ArrayList<Disponivel>();
        for (String pasta : List.of(ServicoBackup.DIARIOS, ServicoBackup.SEMANAIS, ServicoBackup.MENSAIS)) {
            for (var a : rclone.listar(rclone.caminho(pasta))) {
                if (Retencao.NOME.matcher(a.nome()).matches()) {
                    lista.add(new Disponivel(pasta, a.nome(), a.tamanho()));
                }
            }
        }
        lista.sort(Comparator.comparing(Disponivel::nome).reversed().thenComparing(Disponivel::pasta));
        return lista;
    }

    private Disponivel localizar(String nome) {
        var todos = listar();
        if (todos.isEmpty()) {
            throw new BackupException("Nenhum backup encontrado em " + cfg.raizRemota() + ".");
        }
        if (nome == null || nome.equals("mais-recente")) {
            return todos.getFirst();
        }
        return todos.stream().filter(d -> d.nome().equals(nome)).findFirst()
            .orElseThrow(() -> new BackupException("Backup não encontrado: " + nome + ". Use o comando listar."));
    }

    private record Preparado(Disponivel origem, Pacote.Manifesto manifesto, Path dump) {
    }

    /** Baixa, confere o hash, decifra e valida o pacote. Nenhum banco é alterado aqui. */
    private Preparado preparar(String nome, Path tmp, List<String> log) throws IOException {
        Chave chave = cfg.chave();
        Disponivel d;
        Path cifrado;
        Path local = nome != null && nome.endsWith(".fbk") ? Path.of(nome) : null;
        if (local != null && Files.isRegularFile(local)) {
            d = new Disponivel("arquivo local", local.getFileName().toString(), Files.size(local));
            cifrado = tmp.resolve(d.nome());
            Files.copy(local, cifrado);
            log.add("arquivo local: " + local);
        } else {
            d = localizar(nome);
            cifrado = tmp.resolve(d.nome());
            rclone.baixar(rclone.caminho(d.pasta(), d.nome()), cifrado);
            if (!Pacote.md5(cifrado).equals(rclone.md5(rclone.caminho(d.pasta()), d.nome()))) {
                throw new BackupException("O arquivo baixado não confere com o armazenado.");
            }
            log.add("download conferido: " + d.pasta() + "/" + d.nome() + " (" + Files.size(cifrado) + " bytes)");
        }
        Path zip = tmp.resolve("pacote.zip");
        Cripto.decifrarArquivo(chave, cifrado, zip);
        log.add("decifragem e autenticação AES-256-GCM: ok");
        var m = Pacote.verificar(zip);
        log.add("pacote íntegro: banco com " + m.bytesBanco() + " bytes, SHA-256 conferido; criado em " + m.criadoEm());
        Path dump = tmp.resolve(Pacote.BANCO);
        Pacote.extrairBanco(zip, dump);
        log.add("arquivo do banco legível pelo pg_restore: " + pg.conferirArquivo(dump) + " objetos");
        return new Preparado(d, m, dump);
    }

    /** Restaura num banco temporário do servidor de teste, confere e apaga. Não toca na produção. */
    public Relatorio testar(String nome) {
        Instant inicio = Instant.now(relogio);
        var log = new ArrayList<String>();
        Path tmp = cfg.trabalho().resolve("teste-restauracao-" + registro.execucao);
        String temporario = "restauracao_teste_" + registro.execucao;
        Preparado p = null;
        try {
            Conexao servidor = cfg.teste().exigir();
            Files.createDirectories(tmp);
            Permissoes.restringir(tmp);
            p = preparar(nome, tmp, log);
            pg.executar(servidor, "CREATE DATABASE " + temporario);
            try {
                Conexao alvo = servidor.comNome(temporario);
                pg.restaurar(alvo, p.dump());
                log.add("restaurado no banco temporário " + temporario);
                conferir(alvo, p.manifesto(), log);
            } finally {
                pg.executar(servidor, "DROP DATABASE IF EXISTS " + temporario + " WITH (FORCE)");
                log.add("banco temporário apagado");
            }
            registro.evento("teste-restauracao", true, Map.of("backup", p.origem().nome(), "verificacoes", log));
            new EstadoNoBanco(cfg, registro).gravar(EstadoNoBanco.Tipo.TESTE_RESTAURACAO, true, inicio,
                p.origem().nome(), p.origem().bytes(), null, null);
            return new Relatorio(true, p.origem().nome(), log);
        } catch (RuntimeException | IOException e) {
            String msg = mensagem(e);
            log.add("FALHA: " + msg);
            registro.evento("teste-restauracao", false, Map.of("erro", msg));
            String arquivo = p != null ? p.origem().nome() : nome;
            new EstadoNoBanco(cfg, registro).gravar(EstadoNoBanco.Tipo.TESTE_RESTAURACAO, false, inicio, arquivo,
                null, "teste-restauracao", msg);
            return new Relatorio(false, arquivo, log);
        } finally {
            ServicoBackup.apagarPasta(tmp);
        }
    }

    /**
     * Restauração real no banco {@code destino}, que precisa estar VAZIO. {@code confirmacao} precisa repetir o nome
     * do banco de destino: protege contra restaurar no lugar errado por engano de configuração.
     */
    public Relatorio restaurar(String nome, String confirmacao) {
        var log = new ArrayList<String>();
        Path tmp = cfg.trabalho().resolve("restauracao-" + registro.execucao);
        try {
            Conexao destino = cfg.destino().exigir();
            if (!destino.nome().equals(confirmacao)) {
                throw new BackupException("Restauração cancelada: repita o nome do banco de destino em --confirmar "
                    + "(esperado: " + destino.nome() + ").");
            }
            long tabelas = pg.tabelasNoPublic(destino);
            if (tabelas > 0) {
                throw new BackupException("O banco de destino " + destino + " já tem " + tabelas + " tabela(s). A "
                    + "restauração só é feita num banco VAZIO: crie um banco novo no Neon (docs/BACKUP.md §6).");
            }
            Files.createDirectories(tmp);
            Permissoes.restringir(tmp);
            var p = preparar(nome, tmp, log);
            pg.restaurar(destino, p.dump());
            log.add("restaurado em " + destino);
            conferir(destino, p.manifesto(), log);
            registro.evento("restauracao", true, Map.of("backup", p.origem().nome(), "destino", destino.toString()));
            return new Relatorio(true, p.origem().nome(), log);
        } catch (RuntimeException | IOException e) {
            String msg = mensagem(e);
            log.add("FALHA: " + msg);
            registro.evento("restauracao", false, Map.of("erro", msg));
            return new Relatorio(false, nome, log);
        } finally {
            ServicoBackup.apagarPasta(tmp);
        }
    }

    /** Impressão igual à do manifesto + regras de consistência + época nova. */
    private void conferir(Conexao alvo, Pacote.Manifesto m, List<String> log) {
        try (Connection c = alvo.abrir()) {
            Impressao restaurada = Impressao.tirar(c);
            List<String> diferencas = m.impressao().diferencas(restaurada);
            if (!diferencas.isEmpty()) {
                throw new BackupException("O banco restaurado não confere com o backup: " + diferencas);
            }
            log.add("tabelas e linhas iguais ao backup: " + restaurada.linhas().size() + " tabelas, "
                + restaurada.totalDeLinhas() + " linhas");
            for (var s : restaurada.somas().entrySet()) {
                log.add("igual ao backup: " + s.getKey());
            }
            for (var regra : Impressao.REGRAS.entrySet()) {
                long violacoes = Impressao.numero(c, regra.getValue());
                if (violacoes != 0) {
                    throw new BackupException("Inconsistência no banco restaurado (" + regra.getKey() + "): "
                        + violacoes);
                }
                log.add("consistência: " + regra.getKey());
            }
            String anterior = Impressao.texto(c, "SELECT epoca_sincronizacao FROM sistema WHERE id = 1");
            Impressao.numero(c, "WITH t AS (UPDATE sistema SET epoca_sincronizacao = gen_random_uuid() WHERE id = 1 "
                + "RETURNING 1) SELECT count(*) FROM t");
            String nova = Impressao.texto(c, "SELECT epoca_sincronizacao FROM sistema WHERE id = 1");
            if (nova.equals(anterior)) {
                throw new BackupException("A época de sincronização não mudou.");
            }
            log.add("época de sincronização trocada: os aparelhos vão baixar tudo de novo e reenviar o que falta");
        } catch (SQLException e) {
            throw Postgres.erroBanco("Falha ao conferir o banco restaurado", e);
        }
    }

    private static String mensagem(Exception e) {
        return e instanceof BackupException ? e.getMessage() : e.getClass().getSimpleName() + ": " + e.getMessage();
    }
}
