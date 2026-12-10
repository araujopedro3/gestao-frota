package br.com.gestaofrota.backup.ferramenta;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.fail;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.gestaofrota.PostgresTeste;
import br.com.gestaofrota.RelogioDeTeste;
import br.com.gestaofrota.operacao.Cenario;
import br.com.gestaofrota.usuarios.ClienteApi;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Fase 8: o backup de ponta a ponta, com PostgreSQL REAL, pg_dump/pg_restore 18 de verdade e o rclone de verdade.
 * O "Google Drive" é um remote do tipo local do rclone (uma pasta): o mesmo programa, os mesmos comandos, sem conta.
 *
 * <p>Ferramentas (variáveis de ambiente):
 * <ul>
 *   <li>BACKUP_TESTE_RCLONE: caminho do rclone;</li>
 *   <li>BACKUP_TESTE_PG_BIN (pasta do pg_dump 18) ou BACKUP_TESTE_PG_PREFIXO (ex.: "bash|pg-docker.sh", que roda
 *       o pg_dump 18 num contêiner);</li>
 *   <li>BACKUP_TESTE_OBRIGATORIO=true no CI: sem as ferramentas, o teste FALHA em vez de ser pulado.</li>
 * </ul>
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresTeste.class, RelogioDeTeste.Config.class})
@TestPropertySource(properties = "teste.banco=operacao")
class BackupIntegracaoTest {

    private static final String SENHA_PAPEL = "senha-do-papel-de-backup-teste";
    /** Domingo, dia 1º, 02:00 em Brasília: cria o diário, o semanal e o mensal de uma vez. */
    private static final Clock DOMINGO_DIA_1 = em("2026-11-01T05:00:00Z");

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired PostgreSQLContainer postgres;

    @TempDir Path dir;
    Cenario c;
    ClienteApi api;
    Map<String, String> base;
    Path remoto;

    @BeforeEach
    void preparar() throws Exception {
        String rclone = ferramenta("BACKUP_TESTE_RCLONE");
        String pgBin = System.getenv("BACKUP_TESTE_PG_BIN");
        String pgPrefixo = System.getenv("BACKUP_TESTE_PG_PREFIXO");
        boolean temPg = (pgBin != null && !pgBin.isBlank()) || (pgPrefixo != null && !pgPrefixo.isBlank());
        if (rclone == null || !temPg) {
            if ("true".equals(System.getenv("BACKUP_TESTE_OBRIGATORIO"))) {
                fail("rclone e pg_dump 18 são obrigatórios neste ambiente (BACKUP_TESTE_RCLONE e BACKUP_TESTE_PG_*).");
            }
            assumeTrue(false, "rclone ou pg_dump 18 indisponível: defina BACKUP_TESTE_RCLONE e BACKUP_TESTE_PG_*");
        }
        c = new Cenario(mvc, jdbc);
        api = c.api;
        criarPapelDoBackupSeFaltar();

        remoto = dir.resolve("drive");
        Path conf = dir.resolve("rclone.conf");
        Files.writeString(conf, "[teste]\ntype = local\n");
        base = new HashMap<>();
        base.putAll(conexao("ORIGEM", postgres.getDatabaseName(), "backup_frota", SENHA_PAPEL));
        base.putAll(conexao("TESTE", "postgres", postgres.getUsername(), postgres.getPassword()));
        base.put("BACKUP_RCLONE_EXECUTAVEL", rclone);
        base.put("BACKUP_RCLONE_CONFIG", conf.toString());
        base.put("BACKUP_REMOTO", "teste");
        base.put("BACKUP_REMOTO_PASTA", remoto.toString().replace('\\', '/'));
        base.put("BACKUP_CHAVE", Chave.gerar().texto());
        base.put("BACKUP_TRABALHO_DIRETORIO", dir.resolve("trabalho").toString());
        if (pgBin != null && !pgBin.isBlank()) {
            base.put("BACKUP_PG_BIN", pgBin);
        }
        if (pgPrefixo != null && !pgPrefixo.isBlank()) {
            base.put("BACKUP_PG_PREFIXO", pgPrefixo);
        }
    }

    @Test
    void backupCompletoConfirmadoNoDriveERestauradoComAsMesmasContas() throws Exception {
        String viagem = frotaComDinheiro();
        long sessoes = jdbc.sql("SELECT count(*) FROM sessoes").query(Long.class).single();
        assertThat(sessoes).as("há sessões abertas no banco de origem").isPositive();

        var r = new ServicoBackup(cfg(Map.of()), DOMINGO_DIA_1).executar();

        assertThat(r.sucesso()).as(r.mensagem()).isTrue();
        assertThat(r.arquivo()).isEqualTo("frota_20261101_020000.fbk");
        assertThat(r.pastas()).containsExactly("Diarios", "Semanais", "Mensais");
        for (String pasta : r.pastas()) {
            assertThat(nomes(pasta)).containsExactly(r.arquivo());
        }
        byte[] noDrive = Files.readAllBytes(remoto.resolve("Diarios").resolve(r.arquivo()));
        assertThat(Arrays.copyOf(noDrive, 4)).as("cifrado com o cabeçalho próprio").isEqualTo(Cripto.MAGICO);
        assertThat(new String(noDrive, StandardCharsets.ISO_8859_1)).doesNotContain("Cooperativa");

        // O resultado ficou na tabela que alimenta a faixa do gestor, gravado pelo papel só leitura.
        assertThat(ultimo("BACKUP")).isEqualTo(r.arquivo() + " true");

        // Teste de restauração (o mesmo comando do workflow mensal): banco temporário criado, conferido e apagado.
        var saida = rodar("testar-restauracao", "--backup", "mais-recente");
        assertThat(saida.codigo()).as(saida.texto()).isZero();
        assertThat(saida.texto()).contains("tabelas e linhas iguais ao backup", "igual ao backup: totais por viagem",
            "consistência: sequência das alterações", "época de sincronização trocada", "banco temporário apagado",
            "SUCESSO");
        assertThat(jdbc.sql("SELECT count(*) FROM pg_database WHERE datname LIKE 'restauracao_teste_%'")
            .query(Long.class).single()).isZero();
        assertThat(ultimo("TESTE_RESTAURACAO")).isEqualTo(r.arquivo() + " true");

        // Restauração de verdade num banco vazio: mesmos dados de negócio, sem sessões, com época nova.
        String destino = bancoVazio();
        var restaurado = new ServicoRestauracao(cfg(conexao("DESTINO", destino, postgres.getUsername(),
            postgres.getPassword())), DOMINGO_DIA_1).restaurar(r.arquivo(), destino);
        assertThat(restaurado.sucesso()).as(String.join("\n", restaurado.verificacoes())).isTrue();
        try (Connection novo = abrir(destino)) {
            assertThat(Impressao.numero(novo, "SELECT count(*) FROM sessoes")).isZero();
            assertThat(Impressao.numero(novo, "SELECT count(*) FROM tentativas_login")).isZero();
            assertThat(Impressao.numero(novo, "SELECT count(*) FROM usuarios"))
                .isEqualTo(jdbc.sql("SELECT count(*) FROM usuarios").query(Long.class).single());
            assertThat(Impressao.texto(novo, "SELECT sum(valor)::text FROM despesas WHERE cancelado_em IS NULL "
                + "AND viagem_id = '" + viagem + "'")).isEqualTo("3600.00");
            assertThat(Impressao.texto(novo, "SELECT epoca_sincronizacao::text FROM sistema"))
                .isNotEqualTo(jdbc.sql("SELECT epoca_sincronizacao::text FROM sistema").query(String.class).single());
        } finally {
            apagarBanco(destino);
        }
    }

    @Test
    void papelDoBackupSoLeEInsereNaTabelaDeBackups() throws Exception {
        frotaComDinheiro();
        try (Connection papel = DriverManager.getConnection(postgres.getJdbcUrl(), "backup_frota", SENHA_PAPEL)) {
            assertThat(Impressao.numero(papel, "SELECT count(*) FROM despesas")).isPositive();
            for (String proibido : List.of("UPDATE viagens SET cliente = 'x'", "DELETE FROM backups",
                "UPDATE backups SET sucesso = true", "INSERT INTO viagens (id) VALUES (gen_random_uuid())",
                "CREATE TABLE intrusa (id int)")) {
                assertThatThrownBy(() -> papel.createStatement().execute(proibido)).as(proibido)
                    .isInstanceOf(SQLException.class).hasMessageContaining("permission denied");
            }
        }
    }

    @Test
    void retencaoMantemOsMaisRecentesESemanaisEMensaisIndependentes() throws Exception {
        frotaComDinheiro();
        var cfg = cfg(Map.of("BACKUP_RETENCAO_DIARIOS", "2", "BACKUP_RETENCAO_SEMANAIS", "1"));
        // Envio interrompido de uma execução antiga: é removido pela retenção.
        Files.createDirectories(remoto.resolve("Diarios"));
        Files.writeString(remoto.resolve("Diarios/frota_20261130_020000.fbk.parcial"), "metade");

        for (String dia : List.of("2026-12-01", "2026-12-02", "2026-12-03", "2026-12-06")) {
            var r = new ServicoBackup(cfg, em(dia + "T05:00:00Z")).executar();
            assertThat(r.sucesso()).as(dia + ": " + r.mensagem()).isTrue();
        }

        assertThat(nomes("Diarios")).containsExactly("frota_20261203_020000.fbk", "frota_20261206_020000.fbk");
        assertThat(nomes("Semanais")).as("domingo 06/12 substitui o de 01/12").containsExactly(
            "frota_20261206_020000.fbk");
        assertThat(nomes("Mensais")).containsExactly("frota_20261201_020000.fbk");
    }

    @Test
    void falhaNoDriveNaoApagaNadaEFicaRegistradaParaOGestor() throws Exception {
        frotaComDinheiro();
        assertThat(new ServicoBackup(cfg(Map.of()), DOMINGO_DIA_1).executar().sucesso()).isTrue();
        List<String> antes = nomes("Diarios");

        var r = new ServicoBackup(cfg(Map.of("BACKUP_REMOTO", "remoto_que_nao_existe")), em("2026-11-02T05:00:00Z"))
            .executar();

        assertThat(r.sucesso()).isFalse();
        assertThat(r.mensagem()).startsWith("Falha na etapa validacao");
        assertThat(nomes("Diarios")).isEqualTo(antes);
        assertThat(ultimo("BACKUP")).isEqualTo("frota_20261102_020000.fbk false validacao");
    }

    @Test
    void backupAlteradoOuComChaveErradaNaoERestaurado() throws Exception {
        frotaComDinheiro();
        var r = new ServicoBackup(cfg(Map.of()), DOMINGO_DIA_1).executar();
        assertThat(r.sucesso()).as(r.mensagem()).isTrue();
        byte[] original = Files.readAllBytes(remoto.resolve("Diarios").resolve(r.arquivo()));

        Path alterado = dir.resolve("alterado.fbk");
        byte[] bytes = original.clone();
        bytes[bytes.length / 2] ^= 1;
        Files.write(alterado, bytes);
        var t1 = new ServicoRestauracao(cfg(Map.of()), DOMINGO_DIA_1).testar(alterado.toString());
        assertThat(t1.sucesso()).isFalse();
        assertThat(String.join("\n", t1.verificacoes())).contains("arquivo alterado, incompleto ou chave incorreta");

        Path copia = dir.resolve("copia.fbk");
        Files.write(copia, original);
        var t2 = new ServicoRestauracao(cfg(Map.of("BACKUP_CHAVE", Chave.gerar().texto())), DOMINGO_DIA_1)
            .testar(copia.toString());
        assertThat(t2.sucesso()).isFalse();
        assertThat(String.join("\n", t2.verificacoes())).contains("cifrado com outra chave");

        var t3 = new ServicoRestauracao(cfg(Map.of()), DOMINGO_DIA_1).testar(copia.toString());
        assertThat(t3.sucesso()).as(String.join("\n", t3.verificacoes())).isTrue();
    }

    @Test
    void restauracaoRealSoEmBancoVazioEComONomeConfirmado() throws Exception {
        frotaComDinheiro();
        var r = new ServicoBackup(cfg(Map.of()), DOMINGO_DIA_1).executar();
        assertThat(r.sucesso()).as(r.mensagem()).isTrue();
        String producao = postgres.getDatabaseName();
        var naProducao = new ServicoRestauracao(cfg(conexao("DESTINO", producao, postgres.getUsername(),
            postgres.getPassword())), DOMINGO_DIA_1);

        var semConfirmar = naProducao.restaurar(r.arquivo(), "outro");
        assertThat(semConfirmar.sucesso()).isFalse();
        assertThat(semConfirmar.verificacoes().getLast()).contains("repita o nome do banco de destino");

        var comDados = naProducao.restaurar(r.arquivo(), producao);
        assertThat(comDados.sucesso()).isFalse();
        assertThat(comDados.verificacoes().getLast()).contains("só é feita num banco VAZIO");
        assertThat(jdbc.sql("SELECT count(*) FROM despesas").query(Long.class).single()).isPositive();
    }

    @Test
    void semConfiguracaoAFerramentaExplicaOQueFalta() {
        var semChave = new HashMap<>(base);
        semChave.remove("BACKUP_CHAVE");
        var r = new ServicoBackup(ConfigBackup.carregar(semChave), DOMINGO_DIA_1).executar();
        assertThat(r.sucesso()).isFalse();
        assertThat(r.mensagem()).contains("BACKUP_CHAVE");

        var pooler = new HashMap<>(base);
        pooler.put("BACKUP_ORIGEM_HOST", "ep-exemplo-pooler.us-east-1.aws.neon.tech");
        assertThat(rodar(pooler, "verificar").texto()).contains("conexão DIRETA do Neon");

        assertThat(rodar(Map.of(), "comando-inexistente").codigo()).isEqualTo(2);
    }

    // ------------------------------------------------------------------------------------------------------------

    /** Viagem concluída: despesas 3.000 + 600 (+ 999,99 cancelada) e recebimentos 6.000 (+ 100 estornado). */
    private String frotaComDinheiro() throws Exception {
        var ana = c.motorista("Ana Backup");
        String v = c.viagem(ana, "10000.00").get("viagem").get("id").asString();
        c.iniciar(ana, v, 100_000);
        despesa(v, "COMBUSTIVEL", "3000.00");
        despesa(v, "PEDAGIO", "600.00");
        String errada = despesa(v, "OUTROS", "999.99");
        api.postCom(c.gestor(), "/api/gestor/despesas/" + errada + "/cancelar", Map.of("motivo", "Lançada duas vezes"))
            .andExpect(status().isOk());
        c.finalizar(ana, v, 101_000);
        recebimento(v, "6000.00");
        String estorno = recebimento(v, "100.00");
        api.postCom(c.gestor(), "/api/gestor/recebimentos/" + estorno + "/estornar", Map.of("motivo", "Valor errado"))
            .andExpect(status().isOk());
        return v;
    }

    private String despesa(String viagem, String categoria, String valor) throws Exception {
        return api.ler(api.postCom(c.gestor(), "/api/gestor/viagens/" + viagem + "/despesas",
            Map.of("categoria", categoria, "valor", valor, "data", Cenario.hoje().toString()))
            .andExpect(status().isCreated())).get("despesa").get("id").asString();
    }

    private String recebimento(String viagem, String valor) throws Exception {
        return api.ler(api.postCom(c.gestor(), "/api/gestor/viagens/" + viagem + "/recebimentos",
            Map.of("valor", valor, "data", Cenario.hoje().toString(), "forma", "PIX"))
            .andExpect(status().isCreated())).get("id").asString();
    }

    /** Executa o MESMO arquivo SQL que o dono roda no Neon (infra/backup/papel-backup.sql). */
    private void criarPapelDoBackupSeFaltar() throws Exception {
        if (jdbc.sql("SELECT count(*) FROM pg_roles WHERE rolname = 'backup_frota'").query(Long.class).single() > 0) {
            return;
        }
        String sql = Files.readString(Path.of("../infra/backup/papel-backup.sql"))
            .replace("SENHA_DO_BACKUP", SENHA_PAPEL);
        for (String comando : sql.replaceAll("(?m)^--.*$", "").split(";")) {
            if (!comando.isBlank()) {
                jdbc.sql(comando).update();
            }
        }
    }

    /** A última linha gravada na tabela backups (outras classes de teste também gravam nela). */
    private String ultimo(String tipo) {
        return jdbc.sql("""
                SELECT concat_ws(' ', arquivo, sucesso::text, etapa) FROM backups WHERE tipo = :t
                ORDER BY registrado_em DESC LIMIT 1""").param("t", tipo).query(String.class).single();
    }

    private Map<String, String> conexao(String grupo, String banco, String usuario, String senha) {
        String p = "BACKUP_" + grupo + "_";
        return Map.of(p + "HOST", postgres.getHost(), p + "PORTA", String.valueOf(postgres.getMappedPort(5432)),
            p + "NOME", banco, p + "USUARIO", usuario, p + "SENHA", senha, p + "SSL", "disable");
    }

    private ConfigBackup cfg(Map<String, String> extra) {
        var m = new HashMap<>(base);
        m.putAll(extra);
        return ConfigBackup.carregar(m);
    }

    private record Saida(int codigo, String texto) {
    }

    private Saida rodar(String... args) {
        return rodar(base, args);
    }

    private static Saida rodar(Map<String, String> ambiente, String... args) {
        var buffer = new ByteArrayOutputStream();
        PrintStream out = System.out;
        PrintStream err = System.err;
        var captura = new PrintStream(buffer, true, StandardCharsets.UTF_8);
        System.setOut(captura);
        System.setErr(captura);
        try {
            int codigo = FerramentaBackup.executar(args, ambiente, DOMINGO_DIA_1);
            return new Saida(codigo, buffer.toString(StandardCharsets.UTF_8));
        } finally {
            System.setOut(out);
            System.setErr(err);
        }
    }

    private List<String> nomes(String pasta) throws Exception {
        Path p = remoto.resolve(pasta);
        if (!Files.isDirectory(p)) {
            return List.of();
        }
        try (Stream<Path> s = Files.list(p)) {
            return s.map(x -> x.getFileName().toString()).sorted().toList();
        }
    }

    private String bancoVazio() {
        String nome = "restaurado_" + UUID.randomUUID().toString().substring(0, 8);
        jdbc.sql("CREATE DATABASE " + nome).update();
        return nome;
    }

    private void apagarBanco(String nome) {
        jdbc.sql("DROP DATABASE IF EXISTS " + nome + " WITH (FORCE)").update();
    }

    private Connection abrir(String banco) throws SQLException {
        String url = postgres.getJdbcUrl().replace("/" + postgres.getDatabaseName(), "/" + banco);
        return DriverManager.getConnection(url, postgres.getUsername(), postgres.getPassword());
    }

    private static String ferramenta(String variavel) {
        String v = System.getenv(variavel);
        return v == null || v.isBlank() ? null : v;
    }

    private static Clock em(String instante) {
        return Clock.fixed(Instant.parse(instante), ZoneOffset.UTC);
    }
}
