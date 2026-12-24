package com.footyplanner;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import java.util.List;

/**
 * Enforces modular monolith boundaries (ADR 0003) and Pragmatic Clean layering (ADR 0005).
 */
@AnalyzeClasses(packages = "com.footyplanner", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    private static final List<String> MODULES = List.of("catalog", "ingest", "trips", "auth", "notifications");

    @ArchTest
    static final ArchRule modulesShouldBeFreeOfCycles = slices().matching("com.footyplanner.(*)..")
            .should()
            .beFreeOfCycles()
            .allowEmptyShould(true);

    @ArchTest
    void modulesShouldNotAccessOtherModulesInternals(JavaClasses classes) {
        for (String module : MODULES) {
            noClasses()
                    .that()
                    .resideOutsideOfPackage("com.footyplanner." + module + "..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAnyPackage(
                            "com.footyplanner." + module + ".application..",
                            "com.footyplanner." + module + ".domain..",
                            "com.footyplanner." + module + ".infrastructure..")
                    .allowEmptyShould(true)
                    .because("Only " + module + ".api and " + module + ".events are public")
                    .check(classes);
        }
    }

    @ArchTest
    static final ArchRule domainShouldNotDependOnAnything = noClasses()
            .that()
            .resideInAPackage("..domain..")
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage(
                    "..application..",
                    "..api..",
                    "..infrastructure..",
                    "com.fasterxml.jackson..",
                    "io.github.resilience4j..",
                    "jakarta.persistence..",
                    "org.springframework..")
            .allowEmptyShould(true)
            .because("domain must stay pure Java with no outer-layer or framework imports");

    @ArchTest
    static final ArchRule applicationShouldNotDependOnApiOrInfra = noClasses()
            .that()
            .resideInAPackage("..application..")
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage("..api..", "..infrastructure..", "io.github.resilience4j..")
            .allowEmptyShould(true)
            .because("application cannot depend on api, infrastructure, or Resilience4j");

    @ArchTest
    static final ArchRule apiShouldNotDependOnInfra = noClasses()
            .that()
            .resideInAPackage("..api..")
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage("..infrastructure..")
            .allowEmptyShould(true)
            .because("api cannot depend on infrastructure");
}
