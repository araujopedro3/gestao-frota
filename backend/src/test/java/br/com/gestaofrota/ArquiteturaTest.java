package br.com.gestaofrota;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.Architectures.layeredArchitecture;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/**
 * Regras de arquitetura de docs/ARQUITETURA.md verificadas a cada build: se alguém fizer o domínio depender de um
 * controller, ou um módulo mexer nas tabelas de outro, o teste falha.
 */
@AnalyzeClasses(packages = "br.com.gestaofrota", importOptions = ImportOption.DoNotIncludeTests.class)
class ArquiteturaTest {

    /** api → aplicacao → dominio; infraestrutura liga tudo. Ninguém depende da api. */
    @ArchTest
    static final ArchRule camadas = layeredArchitecture().consideringOnlyDependenciesInLayers()
        .layer("api").definedBy("..api..")
        .layer("aplicacao").definedBy("..aplicacao..")
        .layer("dominio").definedBy("..dominio..")
        .layer("infraestrutura").definedBy("..infraestrutura..")
        .whereLayer("api").mayOnlyBeAccessedByLayers("infraestrutura")
        .whereLayer("aplicacao").mayOnlyBeAccessedByLayers("api", "infraestrutura")
        .whereLayer("dominio").mayOnlyBeAccessedByLayers("aplicacao", "api", "infraestrutura");

    @ArchTest
    static final ArchRule dominioNaoConheceWeb = noClasses().that().resideInAPackage("..dominio..")
        .should().dependOnClassesThat().resideInAnyPackage("org.springframework.web..", "jakarta.servlet..",
            "org.springframework.http..");

    /** Um módulo usa o outro só pela camada de aplicação (nunca pelo domínio, repositórios ou controllers dele). */
    @ArchTest
    static final ArchRule usuariosSoPelaAplicacao = soPelaAplicacao("usuarios");

    @ArchTest
    static final ArchRule frotaSoPelaAplicacao = soPelaAplicacao("frota");

    @ArchTest
    static final ArchRule viagensSoPelaAplicacao = soPelaAplicacao("viagens");

    @ArchTest
    static final ArchRule financeiroSoPelaAplicacao = soPelaAplicacao("financeiro");

    @ArchTest
    static final ArchRule sincronizacaoSoPelaAplicacao = soPelaAplicacao("sincronizacao");

    @ArchTest
    static final ArchRule relatoriosSoPelaAplicacao = soPelaAplicacao("relatorios");

    @ArchTest
    static final ArchRule backupSoPelaAplicacao = soPelaAplicacao("backup");

    @ArchTest
    static final ArchRule notificacoesSoPelaAplicacao = soPelaAplicacao("notificacoes");

    @ArchTest
    static final ArchRule anexosSoPelaAplicacao = soPelaAplicacao("anexos");

    /** Anexos ficam na ponta (10.8): usam o financeiro para saber quem vê, e ninguém depende deles. */
    @ArchTest
    static final ArchRule ninguemDependeDosAnexos = noClasses()
        .that().resideOutsideOfPackage("br.com.gestaofrota.anexos..")
        .should().dependOnClassesThat().resideInAPackage("br.com.gestaofrota.anexos..");

    /** Notificações ficam na ponta (10.7): ouvem os eventos das viagens, e ninguém depende delas. */
    @ArchTest
    static final ArchRule ninguemDependeDasNotificacoes = noClasses()
        .that().resideOutsideOfPackage("br.com.gestaofrota.notificacoes..")
        .should().dependOnClassesThat().resideInAPackage("br.com.gestaofrota.notificacoes..");

    /**
     * A ferramenta de backup roda fora do Spring (GitHub Actions): não usa outros módulos nem o Spring, e nenhuma
     * classe do sistema a chama. Ela conversa com o banco só por JDBC e pelos programas pg_dump/pg_restore.
     */
    @ArchTest
    static final ArchRule ferramentaDeBackupIsolada = noClasses()
        .that().resideInAPackage("br.com.gestaofrota.backup.ferramenta..")
        .should().dependOnClassesThat().resideInAnyPackage("org.springframework..", "br.com.gestaofrota.usuarios..",
            "br.com.gestaofrota.frota..", "br.com.gestaofrota.viagens..", "br.com.gestaofrota.financeiro..",
            "br.com.gestaofrota.sincronizacao..", "br.com.gestaofrota.relatorios..", "br.com.gestaofrota.auditoria..",
            "br.com.gestaofrota.compartilhado..", "br.com.gestaofrota.backup.aplicacao..",
            "br.com.gestaofrota.backup.api..");

    @ArchTest
    static final ArchRule ninguemChamaAFerramentaDeBackup = noClasses()
        .that().resideOutsideOfPackage("br.com.gestaofrota.backup.ferramenta..")
        .should().dependOnClassesThat().resideInAPackage("br.com.gestaofrota.backup.ferramenta..");

    /** Relatórios é só leitura e fica na ponta: nenhum módulo depende dele, e ele não chama casos de uso alheios. */
    @ArchTest
    static final ArchRule ninguemDependeDosRelatorios = noClasses()
        .that().resideOutsideOfPackage("br.com.gestaofrota.relatorios..")
        .should().dependOnClassesThat().resideInAPackage("br.com.gestaofrota.relatorios..");

    @ArchTest
    static final ArchRule relatoriosNaoUsaOutrosModulos = noClasses()
        .that().resideInAPackage("br.com.gestaofrota.relatorios..")
        .should().dependOnClassesThat().resideInAnyPackage("br.com.gestaofrota.frota..", "br.com.gestaofrota.viagens..",
            "br.com.gestaofrota.financeiro..", "br.com.gestaofrota.sincronizacao..");

    /** Ninguém depende da sincronização: ela é a ponta, que chama os casos de uso dos outros módulos. */
    @ArchTest
    static final ArchRule ninguemDependeDaSincronizacao = noClasses()
        .that().resideOutsideOfPackage("br.com.gestaofrota.sincronizacao..")
        .should().dependOnClassesThat().resideInAPackage("br.com.gestaofrota.sincronizacao..");

    /** Sentido único: frota ◄ viagens ◄ financeiro. A volta é feita por interfaces (ex.: CaminhaoEmUso). */
    @ArchTest
    static final ArchRule frotaNaoConheceViagensNemFinanceiro = noClasses()
        .that().resideInAPackage("br.com.gestaofrota.frota..")
        .should().dependOnClassesThat().resideInAnyPackage("br.com.gestaofrota.viagens..",
            "br.com.gestaofrota.financeiro..");

    @ArchTest
    static final ArchRule viagensNaoConheceFinanceiro = noClasses()
        .that().resideInAPackage("br.com.gestaofrota.viagens..")
        .should().dependOnClassesThat().resideInAPackage("br.com.gestaofrota.financeiro..");

    private static ArchRule soPelaAplicacao(String modulo) {
        String base = "br.com.gestaofrota." + modulo;
        return noClasses().that().resideOutsideOfPackage(base + "..")
            .should().dependOnClassesThat().resideInAnyPackage(base + ".dominio..", base + ".api..",
                base + ".infraestrutura..")
            .allowEmptyShould(true);
    }

    @ArchTest
    static final ArchRule compartilhadoNaoDependeDeModulos = noClasses()
        .that().resideInAPackage("br.com.gestaofrota.compartilhado..")
        .should().dependOnClassesThat().resideInAnyPackage("br.com.gestaofrota.usuarios..",
            "br.com.gestaofrota.auditoria..", "br.com.gestaofrota.frota..", "br.com.gestaofrota.viagens..",
            "br.com.gestaofrota.financeiro..", "br.com.gestaofrota.sincronizacao..", "br.com.gestaofrota.relatorios..");
}
