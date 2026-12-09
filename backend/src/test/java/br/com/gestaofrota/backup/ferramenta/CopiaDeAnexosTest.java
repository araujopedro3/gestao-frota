package br.com.gestaofrota.backup.ferramenta;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.fail;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 10.8b (D-058): cópia dos anexos do Drive A para o Drive do backup, com o rclone DE VERDADE. Os dois "Drives" são
 * remotes do tipo local (pastas): os mesmos comandos do workflow, sem conta Google. Não precisa de banco.
 *
 * <p>Precisa de BACKUP_TESTE_RCLONE; no CI, BACKUP_TESTE_OBRIGATORIO=true faz o teste falhar em vez de ser pulado.
 */
class CopiaDeAnexosTest {

    private static final Clock RELOGIO = Clock.fixed(Instant.parse("2026-12-10T05:00:00Z"), ZoneOffset.UTC);

    @TempDir Path dir;
    Path driveA;
    Path anexosNoBackup;
    Map<String, String> ambiente;

    @BeforeEach
    void preparar() throws Exception {
        String rclone = System.getenv("BACKUP_TESTE_RCLONE");
        if (rclone == null || rclone.isBlank()) {
            if ("true".equals(System.getenv("BACKUP_TESTE_OBRIGATORIO"))) {
                fail("rclone é obrigatório neste ambiente (BACKUP_TESTE_RCLONE).");
            }
            assumeTrue(false, "rclone indisponível: defina BACKUP_TESTE_RCLONE");
        }
        driveA = dir.resolve("driveA").resolve("Gestão de Frota - anexos");
        Files.createDirectories(driveA);
        Path driveB = dir.resolve("driveB");
        anexosNoBackup = driveB.resolve(CopiaDeAnexos.PASTA);
        Path conf = dir.resolve("rclone.conf");
        Files.writeString(conf, "[contaA]\ntype = local\n\n[contaB]\ntype = local\n");
        ambiente = new HashMap<>();
        ambiente.put("BACKUP_RCLONE_EXECUTAVEL", rclone);
        ambiente.put("BACKUP_RCLONE_CONFIG", conf.toString());
        ambiente.put("BACKUP_REMOTO", "contaB");
        ambiente.put("BACKUP_REMOTO_PASTA", barras(driveB));
        ambiente.put("BACKUP_ANEXOS_REMOTO", "contaA");
        ambiente.put("BACKUP_ANEXOS_PASTA", barras(driveA));
        ambiente.put("BACKUP_CHAVE", Chave.gerar().texto());
        ambiente.put("BACKUP_TRABALHO_DIRETORIO", dir.resolve("trabalho").toString());
    }

    @Test
    void copiaSoOQueFaltaCifradoENuncaApagaNoBackup() throws Exception {
        byte[] foto = aleatorio(40_000);
        byte[] pdf = "%PDF-1.4 CUPOM SECRETO DO POSTO R$ 420,00".getBytes(StandardCharsets.UTF_8);
        Files.write(driveA.resolve("2026-12-09 despesa 11111111-1111-1111-1111-111111111111.jpg"), foto);
        Files.write(driveA.resolve("2026-12-09 recebimento 22222222-2222-2222-2222-222222222222.pdf"), pdf);

        var primeira = rodar("copiar-anexos");
        assertThat(primeira.codigo()).as(primeira.texto()).isZero();
        assertThat(primeira.texto()).contains("2 anexos na origem, 0 já estavam no backup, 2 copiados agora");
        assertThat(nomes()).containsExactly(
            "2026-12-09 despesa 11111111-1111-1111-1111-111111111111.jpg.cifrado",
            "2026-12-09 recebimento 22222222-2222-2222-2222-222222222222.pdf.cifrado");
        byte[] noBackup = Files.readAllBytes(anexosNoBackup.resolve(
            "2026-12-09 recebimento 22222222-2222-2222-2222-222222222222.pdf.cifrado"));
        assertThat(Arrays.copyOf(noBackup, 4)).as("cifrado com o cabeçalho do backup").isEqualTo(Cripto.MAGICO);
        assertThat(new String(noBackup, StandardCharsets.ISO_8859_1)).doesNotContain("CUPOM SECRETO");

        // Segunda noite, nada novo: nada é enviado de novo.
        var segunda = rodar("copiar-anexos");
        assertThat(segunda.texto()).contains("2 anexos na origem, 2 já estavam no backup, 0 copiados agora");

        // Terceira noite: um anexo novo, um resto ".parcial" de uma execução interrompida, e um anexo que sumiu do
        // Drive A (alguém apagou a mão). Só o novo sobe; o resto é limpo; o que sumiu continua no backup.
        Files.write(driveA.resolve("2026-12-10 despesa 33333333-3333-3333-3333-333333333333.jpg"), aleatorio(1000));
        Files.writeString(anexosNoBackup.resolve("x.jpg.cifrado.parcial"), "pela metade");
        Files.delete(driveA.resolve("2026-12-09 despesa 11111111-1111-1111-1111-111111111111.jpg"));
        var terceira = rodar("copiar-anexos");
        assertThat(terceira.codigo()).as(terceira.texto()).isZero();
        assertThat(terceira.texto()).contains("2 anexos na origem, 1 já estavam no backup, 1 copiados agora");
        assertThat(nomes()).containsExactly(
            "2026-12-09 despesa 11111111-1111-1111-1111-111111111111.jpg.cifrado",
            "2026-12-09 recebimento 22222222-2222-2222-2222-222222222222.pdf.cifrado",
            "2026-12-10 despesa 33333333-3333-3333-3333-333333333333.jpg.cifrado");

        // Recuperação: baixa e decifra tudo, idêntico aos originais (inclusive o que sumiu do Drive A).
        Path recuperados = dir.resolve("recuperados");
        var baixar = rodar("baixar-anexos", "--pasta", recuperados.toString());
        assertThat(baixar.codigo()).as(baixar.texto()).isZero();
        assertThat(baixar.texto()).contains("3 anexos baixados");
        assertThat(Files.readAllBytes(recuperados.resolve("2026-12-09 despesa 11111111-1111-1111-1111-111111111111.jpg")))
            .isEqualTo(foto);
        assertThat(Files.readAllBytes(recuperados.resolve(
            "2026-12-09 recebimento 22222222-2222-2222-2222-222222222222.pdf"))).isEqualTo(pdf);
        assertThat(rodar("baixar-anexos", "--pasta", recuperados.toString()).texto()).contains("0 anexos baixados");
    }

    @Test
    void comOutraChaveNaoRecuperaENaoDeixaArquivoPelaMetade() throws Exception {
        Files.write(driveA.resolve("2026-12-09 despesa 44444444-4444-4444-4444-444444444444.jpg"), aleatorio(500));
        assertThat(rodar("copiar-anexos").codigo()).isZero();

        var outra = new HashMap<>(ambiente);
        outra.put("BACKUP_CHAVE", Chave.gerar().texto());
        Path pasta = dir.resolve("recuperados");
        var r = rodar(outra, "baixar-anexos", "--pasta", pasta.toString());
        assertThat(r.codigo()).isEqualTo(1);
        assertThat(r.texto()).contains("outra chave");
        try (Stream<Path> s = Files.list(pasta)) {
            assertThat(s.toList()).as("nada pela metade na pasta").isEmpty();
        }
    }

    @Test
    void semAPastaNoDriveANadaACopiar() throws Exception {
        Files.delete(driveA);
        var r = rodar("copiar-anexos");
        assertThat(r.codigo()).as(r.texto()).isZero();
        assertThat(r.texto()).contains("0 anexos na origem");
    }

    @Test
    void semChaveFalhaComMensagemClara() {
        var semChave = new HashMap<>(ambiente);
        semChave.remove("BACKUP_CHAVE");
        var r = rodar(semChave, "copiar-anexos");
        assertThat(r.codigo()).isEqualTo(1);
        assertThat(r.texto()).contains("Chave de backup não configurada");
    }

    private List<String> nomes() throws Exception {
        try (Stream<Path> s = Files.list(anexosNoBackup)) {
            return s.map(p -> p.getFileName().toString()).sorted().toList();
        }
    }

    private static byte[] aleatorio(int n) {
        byte[] b = new byte[n];
        new Random(n).nextBytes(b);
        return b;
    }

    private static String barras(Path p) {
        return p.toString().replace('\\', '/');
    }

    private record Saida(int codigo, String texto) {
    }

    private Saida rodar(String... args) {
        return rodar(ambiente, args);
    }

    private static Saida rodar(Map<String, String> ambiente, String... args) {
        var buffer = new ByteArrayOutputStream();
        PrintStream out = System.out;
        PrintStream err = System.err;
        var captura = new PrintStream(buffer, true, StandardCharsets.UTF_8);
        System.setOut(captura);
        System.setErr(captura);
        try {
            int codigo = FerramentaBackup.executar(args, ambiente, RELOGIO);
            return new Saida(codigo, buffer.toString(StandardCharsets.UTF_8));
        } finally {
            System.setOut(out);
            System.setErr(err);
        }
    }
}
