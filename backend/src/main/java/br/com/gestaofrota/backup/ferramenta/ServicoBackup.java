package br.com.gestaofrota.backup.ferramenta;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Backup completo: exporta, empacota, cifra, envia, confirma (hash no Drive + download + decifragem) e SÓ ENTÃO
 * aplica a retenção. Qualquer falha interrompe o processo, é registrada e nunca apaga cópias anteriores.
 */
public class ServicoBackup {

    static final String DIARIOS = "Diarios";
    static final String SEMANAIS = "Semanais";
    static final String MENSAIS = "Mensais";
    private static final DateTimeFormatter CARIMBO = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss");

    public record Resultado(boolean sucesso, String mensagem, String arquivo, List<String> pastas) {
    }

    private final ConfigBackup cfg;
    private final Clock relogio;
    private final Registro registro;
    private final Rclone rclone;
    private final Postgres pg;

    public ServicoBackup(ConfigBackup cfg, Clock relogio) {
        this.cfg = cfg;
        this.relogio = relogio.withZone(cfg.fuso());
        this.registro = new Registro(cfg, this.relogio);
        this.rclone = new Rclone(cfg, registro);
        this.pg = new Postgres(cfg);
    }

    public Resultado executar() {
        Instant inicio = Instant.now(relogio);
        long inicioMs = System.currentTimeMillis(); // duração medida no relógio real, mesmo com relógio fixo em teste
        var resumo = new LinkedHashMap<String, Object>();
        String etapa = "preparacao";
        String nome = null;
        Long bytes = null;
        Path tmp = cfg.trabalho().resolve("execucao-" + registro.execucao);
        try {
            Files.createDirectories(tmp);
            Permissoes.restringir(tmp);
            ZonedDateTime agora = ZonedDateTime.now(relogio);
            nome = "frota_" + CARIMBO.format(agora) + ".fbk";
            resumo.put("arquivo", nome);

            etapa = "validacao";
            Chave chave = cfg.chave();
            var verificacoes = Verificacao.executar(cfg, rclone, pg);
            registro.evento(etapa, true, Map.of("chave", chave.identificador(), "verificacoes", verificacoes.size()));
            for (String pasta : List.of(DIARIOS, SEMANAIS, MENSAIS)) {
                rclone.criarPasta(rclone.caminho(pasta));
            }

            etapa = "exportacao";
            long t = System.currentTimeMillis();
            Path dump = tmp.resolve(Pacote.BANCO);
            Postgres.Exportacao exp = pg.exportar(dump);
            int objetos = pg.conferirArquivo(dump);
            registro.evento(etapa, true, Map.of("bytes", Files.size(dump), "tabelas", exp.impressao().linhas().size(),
                "linhas", exp.impressao().totalDeLinhas(), "objetos", objetos, "ms", System.currentTimeMillis() - t));

            etapa = "compactacao";
            var manifesto = new Pacote.Manifesto(Pacote.FORMATO, "gestao-frota", agora.toOffsetDateTime().toString(),
                cfg.fuso().getId(), chave.identificador(), exp.versaoServidor(), pg.versaoPgDump(), Files.size(dump),
                Pacote.sha256(dump), exp.impressao(), Impressao.SEM_DADOS.stream().sorted().toList(), List.of());
            Path zip = tmp.resolve("pacote.zip");
            Pacote.criar(zip, dump, manifesto);
            Pacote.verificar(zip);
            Files.delete(dump);
            registro.evento(etapa, true, Map.of("bytes", Files.size(zip)));

            etapa = "criptografia";
            Path cifrado = tmp.resolve(nome);
            Cripto.cifrarArquivo(chave, zip, cifrado);
            Path conferencia = tmp.resolve("conferencia.zip");
            Cripto.decifrarArquivo(chave, cifrado, conferencia);
            if (!Pacote.sha256(conferencia).equals(Pacote.sha256(zip))) {
                throw new BackupException("A decifragem de conferência não reproduziu o pacote.");
            }
            Files.delete(conferencia);
            Files.delete(zip);
            bytes = Files.size(cifrado);
            resumo.put("bytes", bytes);
            registro.evento(etapa, true, Map.of("algoritmo", "AES-256-GCM (STREAM)", "bytes", bytes));

            etapa = "espaco-externo";
            var livre = rclone.espacoLivre();
            if (livre.isPresent() && livre.getAsLong() < bytes * 2) {
                throw new BackupException("Espaço insuficiente no Google Drive: livre %d MB, necessário %d MB."
                    .formatted(livre.getAsLong() >> 20, (bytes * 2) >> 20));
            }
            registro.evento(etapa, true, Map.of("livreBytes", livre.isPresent() ? livre.getAsLong() : "desconhecido"));

            // Envio seguro: primeiro como ".parcial"; só vira o nome final depois que o hash confere.
            etapa = "envio";
            t = System.currentTimeMillis();
            String parcial = rclone.caminho(DIARIOS, nome + Retencao.SUFIXO_PARCIAL);
            rclone.enviar(cifrado, parcial);
            String md5 = Pacote.md5(cifrado);
            if (!md5.equals(rclone.md5(rclone.caminho(DIARIOS), nome + Retencao.SUFIXO_PARCIAL))) {
                throw new BackupException("O arquivo enviado não confere (hash diferente).");
            }
            rclone.mover(parcial, rclone.caminho(DIARIOS, nome));
            if (!md5.equals(rclone.md5(rclone.caminho(DIARIOS), nome))) {
                throw new BackupException("O arquivo no destino final não confere.");
            }
            registro.evento(etapa, true, Map.of("destino", DIARIOS + "/" + nome, "md5", md5,
                "ms", System.currentTimeMillis() - t));

            // Verificação real: baixa de volta, decifra e confere o pacote inteiro.
            etapa = "verificacao";
            Path baixado = tmp.resolve("baixado.fbk");
            rclone.baixar(rclone.caminho(DIARIOS, nome), baixado);
            Path recuperado = tmp.resolve("recuperado.zip");
            Cripto.decifrarArquivo(chave, baixado, recuperado);
            Pacote.verificar(recuperado);
            registro.evento(etapa, true, Map.of("recuperavel", true));

            etapa = "promocao";
            var pastas = new ArrayList<>(List.of(DIARIOS));
            LocalDate hoje = agora.toLocalDate();
            if (Retencao.precisaSemanal(hoje, nomes(SEMANAIS))) {
                pastas.add(promover(nome, md5, SEMANAIS));
            }
            if (Retencao.precisaMensal(hoje, nomes(MENSAIS))) {
                pastas.add(promover(nome, md5, MENSAIS));
            }
            resumo.put("pastas", pastas);
            registro.evento(etapa, true, Map.of("pastas", pastas));

            // Retenção somente depois de confirmar que o novo backup está íntegro e recuperável.
            etapa = "retencao";
            int apagados = reter(DIARIOS, cfg.manterDiarios()) + reter(SEMANAIS, cfg.manterSemanais())
                + reter(MENSAIS, cfg.manterMensais());
            registro.evento(etapa, true, Map.of("removidos", apagados));

            resumo.put("duracaoSegundos", (System.currentTimeMillis() - inicioMs) / 1000);
            registro.evento("concluido", true, resumo);
            new EstadoNoBanco(cfg, registro).gravar(EstadoNoBanco.Tipo.BACKUP, true, inicio, nome, bytes, null, null);
            return new Resultado(true, "Backup concluído e confirmado no armazenamento externo.", nome, pastas);
        } catch (RuntimeException | IOException e) {
            String msg = e instanceof BackupException ? e.getMessage()
                : "Erro inesperado (" + e.getClass().getSimpleName() + "): " + e.getMessage();
            registro.evento(etapa, false, Map.of("erro", msg));
            new EstadoNoBanco(cfg, registro).gravar(EstadoNoBanco.Tipo.BACKUP, false, inicio, nome, bytes, etapa, msg);
            return new Resultado(false, "Falha na etapa " + etapa + ": " + msg, null, List.of());
        } finally {
            apagarPasta(tmp);
        }
    }

    private String promover(String nome, String md5, String pasta) {
        rclone.copiarNoRemoto(rclone.caminho(DIARIOS, nome), rclone.caminho(pasta, nome));
        if (!md5.equals(rclone.md5(rclone.caminho(pasta), nome))) {
            throw new BackupException("A cópia em " + pasta + " não confere.");
        }
        return pasta;
    }

    private List<String> nomes(String pasta) {
        return rclone.listar(rclone.caminho(pasta)).stream().map(Rclone.Arquivo::nome).toList();
    }

    private int reter(String pasta, int manter) {
        List<String> nomes = nomes(pasta);
        int n = 0;
        for (String velho : Retencao.excedentes(nomes, manter)) {
            rclone.apagar(rclone.caminho(pasta, velho));
            registro.evento("retencao-remocao", true, Map.of("pasta", pasta, "arquivo", velho));
            n++;
        }
        for (String incompleto : Retencao.incompletos(nomes)) {
            rclone.apagar(rclone.caminho(pasta, incompleto));
            registro.evento("backup-incompleto-removido", true, Map.of("pasta", pasta, "arquivo", incompleto));
            n++;
        }
        return n;
    }

    static void apagarPasta(Path pasta) {
        if (!Files.exists(pasta)) {
            return;
        }
        try (Stream<Path> s = Files.walk(pasta)) {
            for (Path p : s.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(p);
            }
        } catch (IOException e) {
            System.err.println("Aviso: não foi possível limpar " + pasta);
        }
    }
}
