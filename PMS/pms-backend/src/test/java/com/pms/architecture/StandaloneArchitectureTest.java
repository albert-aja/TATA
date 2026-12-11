package com.pms.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/** Guard rails from docs/architecture: PMS is standalone and modules talk through interfaces only. */
@AnalyzeClasses(packages = "com.pms", importOptions = ImportOption.DoNotIncludeTests.class)
class StandaloneArchitectureTest {

    @ArchTest
    static final ArchRule pmsNeverDependsOnSms =
            noClasses().that().resideInAPackage("com.pms..")
                    .should().dependOnClassesThat().resideInAPackage("com.sms..")
                    .because("PMS must run without any SMS code, database or service");

    @ArchTest
    static final ArchRule orgDoesNotTouchIam =
            noClasses().that().resideInAPackage("com.pms.org..")
                    .should().dependOnClassesThat().resideInAPackage("com.pms.iam..")
                    .because("modules interact through platform interfaces, not each other's classes");

    @ArchTest
    static final ArchRule iamDoesNotTouchOrg =
            noClasses().that().resideInAPackage("com.pms.iam..")
                    .should().dependOnClassesThat().resideInAPackage("com.pms.org..")
                    .because("iam verifies locations through platform.scope.LocationDirectory");

    @ArchTest
    static final ArchRule platformDoesNotDependOnOrg =
            noClasses().that().resideInAPackage("com.pms.platform..")
                    .should().dependOnClassesThat().resideInAPackage("com.pms.org..")
                    .because("platform is the foundation; org implements platform interfaces, not the reverse");
}
