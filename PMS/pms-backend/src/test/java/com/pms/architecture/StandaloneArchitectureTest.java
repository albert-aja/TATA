package com.pms.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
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

    /** Scoped data must be read through the service that applies ScopeContext (docs 02 §9 data-layer guard). */
    @ArchTest
    static final ArchRule orgRepositoriesAreOnlyUsedByOrgService =
            classes().that().resideInAPackage("com.pms.org..")
                    .and().areAssignableTo(org.springframework.data.repository.Repository.class)
                    .should().onlyHaveDependentClassesThat().haveSimpleName("OrgService")
                    .because("controllers and other classes must not fetch scoped aggregates without the scope checks in OrgService");

    @ArchTest
    static final ArchRule itemModuleDoesNotTouchOrgOrIam =
            noClasses().that().resideInAPackage("com.pms.item..")
                    .should().dependOnClassesThat().resideInAnyPackage("com.pms.org..", "com.pms.iam..")
                    .because("item reaches locations only through platform.scope interfaces (ScopeCatalog, LocationDirectory)");

    @ArchTest
    static final ArchRule itemRepositoriesAreOnlyUsedByItemServices =
            classes().that().resideInAPackage("com.pms.item..")
                    .and().areAssignableTo(org.springframework.data.repository.Repository.class)
                    .should().onlyHaveDependentClassesThat().haveSimpleNameEndingWith("Service")
                    .because("scoped item data must be read through services that apply the scope and permission checks");

    @ArchTest
    static final ArchRule inventoryDoesNotTouchOrgOrIam =
            noClasses().that().resideInAPackage("com.pms.inventory..")
                    .should().dependOnClassesThat().resideInAnyPackage("com.pms.org..", "com.pms.iam..")
                    .because("inventory reaches locations through platform.scope interfaces only");

    @ArchTest
    static final ArchRule inventoryUsesOnlyThePublicItemApi =
            noClasses().that().resideInAPackage("com.pms.inventory..")
                    .should().dependOnClassesThat(JavaClass.Predicates.resideInAPackage("com.pms.item..").and(
                            new DescribedPredicate<JavaClass>("not part of the item module's public API") {
                                @Override public boolean test(JavaClass c) {
                                    return !java.util.Set.of("ItemQuery", "ItemInfo", "ReorderTarget", "ItemUsageChecker", "UomService").contains(c.getSimpleName());
                                }
                            }))
                    .because("inventory may only use ItemQuery, ItemInfo, ItemUsageChecker and UomService from the item module");

    @ArchTest
    static final ArchRule inventoryRepositoriesAreOnlyUsedByInventoryServices =
            classes().that().resideInAPackage("com.pms.inventory..")
                    .and().areAssignableTo(org.springframework.data.repository.Repository.class)
                    .should().onlyHaveDependentClassesThat().haveSimpleNameEndingWith("Service");

    @ArchTest
    static final ArchRule procurementDoesNotTouchOrgOrIam =
            noClasses().that().resideInAPackage("com.pms.procurement..")
                    .should().dependOnClassesThat().resideInAnyPackage("com.pms.org..", "com.pms.iam..")
                    .because("procurement reaches locations through platform.scope interfaces only");

    @ArchTest
    static final ArchRule nobodyDependsOnProcurement =
            noClasses().that().resideOutsideOfPackage("com.pms.procurement..")
                    .should().dependOnClassesThat().resideInAPackage("com.pms.procurement..")
                    .because("procurement sits on top of inventory and item; the dependency never points back");

    @ArchTest
    static final ArchRule procurementUsesOnlyThePublicInventoryAndItemApis =
            noClasses().that().resideInAPackage("com.pms.procurement..")
                    .should().dependOnClassesThat(JavaClass.Predicates.resideInAnyPackage("com.pms.inventory..", "com.pms.item..").and(
                            new DescribedPredicate<JavaClass>("not part of the public API of inventory or item") {
                                @Override public boolean test(JavaClass c) {
                                    return !java.util.Set.of("InventoryPostingService", "PostingCommand", "PostingResult", "LotSpec", "MovementKind", "InventoryClass",
                                            "ItemQuery", "ItemInfo", "UomService").contains(c.getSimpleName());
                                }
                            }))
                    .because("procurement posts stock only through InventoryPostingService and reads items only through ItemQuery/UomService");

    @ArchTest
    static final ArchRule procurementRepositoriesAreOnlyUsedByProcurementServices =
            classes().that().resideInAPackage("com.pms.procurement..")
                    .and().areAssignableTo(org.springframework.data.repository.Repository.class)
                    .should().onlyHaveDependentClassesThat().haveSimpleNameEndingWith("Service");

    @ArchTest
    static final ArchRule bomUsesOnlyPublicItemApis =
            noClasses().that().resideInAPackage("com.pms.bom..")
                    .should().dependOnClassesThat().resideInAnyPackage("com.pms.org..", "com.pms.iam..", "com.pms.inventory..")
                    .because("bom reaches items through ItemQuery/UomService and never touches other modules");

    @ArchTest
    static final ArchRule itemAndInventoryDoNotDependOnBom =
            noClasses().that().resideInAnyPackage("com.pms.item..", "com.pms.inventory..")
                    .should().dependOnClassesThat().resideInAPackage("com.pms.bom..")
                    .because("dependencies point from production to masters, never back");

    @ArchTest
    static final ArchRule routingUsesOnlyPublicApis =
            noClasses().that().resideInAPackage("com.pms.routing..")
                    .should().dependOnClassesThat().resideInAnyPackage("com.pms.org..", "com.pms.iam..", "com.pms.inventory..", "com.pms.bom..")
                    .because("routing reaches items through ItemQuery and workstations through WorkstationDirectory");

    @ArchTest
    static final ArchRule mastersDoNotDependOnRouting =
            noClasses().that().resideInAnyPackage("com.pms.item..", "com.pms.inventory..", "com.pms.bom..")
                    .should().dependOnClassesThat().resideInAPackage("com.pms.routing..")
                    .because("dependencies point from production to masters, never back");

    @ArchTest
    static final ArchRule workOrdersUseOnlyPublicApis =
            noClasses().that().resideInAPackage("com.pms.wo..")
                    .should().dependOnClassesThat(JavaClass.Predicates.resideInAnyPackage("com.pms.org..", "com.pms.iam..", "com.pms.procurement..").or(
                            JavaClass.Predicates.resideInAnyPackage("com.pms.bom..", "com.pms.routing..", "com.pms.inventory..", "com.pms.item..").and(
                                    new DescribedPredicate<JavaClass>("not part of the public API of bom, routing, inventory or item") {
                                        @Override public boolean test(JavaClass c) {
                                            String top = c.getName().replaceAll("\\$.*", "").replaceAll(".*\\.", "");
                                            return !java.util.Set.of("BomQuery", "RoutingQuery", "InventoryPostingService", "PostingCommand", "PostingResult", "LotSpec", "MovementKind",
                                                    "InventoryClass", "LotQuery", "ReservationService", "InventoryTraceQuery", "StockAvailabilityQuery", "ItemQuery", "ItemInfo", "UomService").contains(top);
                                        }
                                    })))
                    .because("wo reaches other modules only through their public APIs and locations through platform.scope interfaces");

    @ArchTest
    static final ArchRule nobodyDependsOnWorkOrders =
            noClasses().that().resideOutsideOfPackage("com.pms.wo..")
                    .should().dependOnClassesThat().resideInAPackage("com.pms.wo..")
                    .because("work orders sit on top of the masters; the dependency never points back");

    @ArchTest
    static final ArchRule notificationUsesOnlyPlatformAndScope =
            noClasses().that().resideInAPackage("com.pms.notification..")
                    .should().dependOnClassesThat().resideInAnyPackage(
                            "com.pms.org..", "com.pms.iam..", "com.pms.item..", "com.pms.inventory..",
                            "com.pms.procurement..", "com.pms.bom..", "com.pms.routing..", "com.pms.wo..", "com.pms.qc..")
                    .because("notification consumes platform domain events and resolves recipients via platform.scope interfaces only");

    @ArchTest
    static final ArchRule nobodyDependsOnNotification =
            noClasses().that().resideOutsideOfPackage("com.pms.notification..")
                    .should().dependOnClassesThat().resideInAPackage("com.pms.notification..")
                    .because("producers emit platform.events instead of coupling to notification");

    @ArchTest
    static final ArchRule qcUsesOnlyPublicApis =
            noClasses().that().resideInAPackage("com.pms.qc..")
                    .should().dependOnClassesThat(JavaClass.Predicates.resideInAnyPackage(
                                    "com.pms.org..", "com.pms.iam..", "com.pms.procurement..",
                                    "com.pms.bom..", "com.pms.routing..", "com.pms.wo..", "com.pms.notification..")
                            .or(JavaClass.Predicates.resideInAnyPackage("com.pms.item..", "com.pms.inventory..").and(
                                    new DescribedPredicate<JavaClass>("not part of the public API of item or inventory") {
                                        @Override public boolean test(JavaClass c) {
                                            String top = c.getName().replaceAll("\\$.*", "").replaceAll(".*\\.", "");
                                            return !java.util.Set.of("ItemQuery", "ItemInfo", "UomService",
                                                    "LotQuery", "LotStatusService", "InventoryTraceQuery").contains(top);
                                        }
                                    })))
                    .because("qc reaches items via ItemQuery/UomService, lots via LotQuery/LotStatusService, and locations via platform.scope");

    @ArchTest
    static final ArchRule nobodyDependsOnQc =
            noClasses().that().resideOutsideOfPackage("com.pms.qc..")
                    .should().dependOnClassesThat().resideInAPackage("com.pms.qc..")
                    .because("other modules talk to quality via platform.qc.IncomingQcGate and platform.events");

    @ArchTest
    static final ArchRule costUsesOnlyPublicApis =
            noClasses().that().resideInAPackage("com.pms.cost..")
                    .should().dependOnClassesThat(JavaClass.Predicates.resideInAnyPackage(
                                    "com.pms.org..", "com.pms.iam..", "com.pms.inventory..",
                                    "com.pms.procurement..", "com.pms.wo..", "com.pms.qc..", "com.pms.notification..")
                            .or(JavaClass.Predicates.resideInAnyPackage("com.pms.item..", "com.pms.bom..", "com.pms.routing..").and(
                                    new DescribedPredicate<JavaClass>("not part of the public API of item, bom, or routing") {
                                        @Override public boolean test(JavaClass c) {
                                            String top = c.getName().replaceAll("\\$.*", "").replaceAll(".*\\.", "");
                                            return !java.util.Set.of("ItemQuery", "ItemInfo", "UomService", "BomQuery", "RoutingQuery")
                                                    .contains(top);
                                        }
                                    })))
                    .because("cost reaches masters via ItemQuery/UomService/BomQuery/RoutingQuery and locations via platform.scope");

    @ArchTest
    static final ArchRule costRepositoriesAreOnlyUsedByCostServices =
            classes().that().resideInAPackage("com.pms.cost..")
                    .and().areAssignableTo(org.springframework.data.repository.Repository.class)
                    .should().onlyHaveDependentClassesThat().haveSimpleNameEndingWith("Service")
                    .because("scoped cost data must be read through services that enforce factory scope and lifecycle rules");

    @ArchTest
    static final ArchRule nobodyDependsOnCost =
            noClasses().that().resideOutsideOfPackage("com.pms.cost..")
                    .should().dependOnClassesThat().resideInAPackage("com.pms.cost..")
                    .because("cost sits downstream of masters and routings; masters never depend on cost");

    @ArchTest
    static final ArchRule approvalUsesOnlyPlatform =
            noClasses().that().resideInAPackage("com.pms.approval..")
                    .should().dependOnClassesThat().resideInAnyPackage(
                            "com.pms.org..", "com.pms.iam..", "com.pms.item..", "com.pms.inventory..",
                            "com.pms.procurement..", "com.pms.bom..", "com.pms.routing..", "com.pms.wo..",
                            "com.pms.qc..", "com.pms.cost..", "com.pms.notification..")
                    .because("approval engine depends only on platform and invokes business callbacks via ApprovalOutcomeHandler");

    @ArchTest
    static final ArchRule otherModulesUseOnlyApprovalPublicApi =
            noClasses().that().resideOutsideOfPackage("com.pms.approval..")
                    .should().dependOnClassesThat(JavaClass.Predicates.resideInAPackage("com.pms.approval..").and(
                            new DescribedPredicate<JavaClass>("not part of the public API of approval") {
                                @Override public boolean test(JavaClass c) {
                                    String top = c.getName().replaceAll("\\$.*", "").replaceAll(".*\\.", "");
                                    return !java.util.Set.of("ApprovalService", "ApprovalOutcomeHandler",
                                            "ApprovalSubmitCommand", "ApprovalDtos").contains(top);
                                }
                            }))
                    .because("business modules communicate with approval only through its public service/callback API");
}
