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
    static final ArchRule modulosSoSeFalamPelaAplicacao = noClasses()
        .that().resideOutsideOfPackage("br.com.gestaofrota.usuarios..")
        .should().dependOnClassesThat().resideInAnyPackage("br.com.gestaofrota.usuarios.dominio..",
            "br.com.gestaofrota.usuarios.api..", "br.com.gestaofrota.usuarios.infraestrutura..")
        .allowEmptyShould(true);

    @ArchTest
    static final ArchRule compartilhadoNaoDependeDeModulos = noClasses()
        .that().resideInAPackage("br.com.gestaofrota.compartilhado..")
        .should().dependOnClassesThat().resideInAnyPackage("br.com.gestaofrota.usuarios..",
            "br.com.gestaofrota.auditoria..", "br.com.gestaofrota.frota..", "br.com.gestaofrota.viagens..",
            "br.com.gestaofrota.financeiro..", "br.com.gestaofrota.sincronizacao..");
}
