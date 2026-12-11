package com.pms.platform.scope;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ScopeContextTest {

    static final UUID LE1 = UUID.randomUUID(), LE2 = UUID.randomUUID();
    static final UUID FA = UUID.randomUUID(), FB = UUID.randomUUID(), FC = UUID.randomUUID();
    static final UUID WA1 = UUID.randomUUID(), WA2 = UUID.randomUUID(), WB1 = UUID.randomUUID();

    /** LE1 owns FA and FB; LE2 owns FC. WA1, WA2 in FA; WB1 in FB. */
    static final ScopeCatalog CATALOG = new ScopeCatalog() {
        public Set<UUID> allFactories() { return Set.of(FA, FB, FC); }
        public Set<UUID> factoriesOfLegalEntity(UUID le) { return le.equals(LE1) ? Set.of(FA, FB) : le.equals(LE2) ? Set.of(FC) : Set.of(); }
        public Optional<UUID> factoryOfWarehouse(UUID w) {
            return Map.of(WA1, FA, WA2, FA, WB1, FB).entrySet().stream().filter(e -> e.getKey().equals(w)).map(Map.Entry::getValue).findFirst();
        }
    };

    private ScopeContext ctx(ScopeGrantView... g) { return ScopeContext.of(List.of(g), CATALOG); }

    @Test void orgGrantCoversAllFactories() {
        var c = ctx(new ScopeGrantView("ORG_VIEW", "ORG", null));
        assertThat(c.factoryIds("ORG_VIEW")).containsExactlyInAnyOrder(FA, FB, FC);
        assertThat(c.can("ORG_VIEW", FC)).isTrue();
    }

    @Test void legalEntityGrantCoversExactlyItsFactories() {
        var c = ctx(new ScopeGrantView("ORG_VIEW", "LEGAL_ENTITY", LE1));
        assertThat(c.factoryIds("ORG_VIEW")).containsExactlyInAnyOrder(FA, FB);
        assertThat(c.can("ORG_VIEW", FC)).isFalse();
    }

    @Test void factoryGrantCoversThatFactoryAndItsWarehouses() {
        var c = ctx(new ScopeGrantView("ORG_VIEW", "FACTORY", FA));
        assertThat(c.can("ORG_VIEW", FA)).isTrue();
        assertThat(c.can("ORG_VIEW", FB)).isFalse();
        assertThat(c.canWarehouse("ORG_VIEW", FA, WA2)).isTrue();
        assertThat(c.canWarehouse("ORG_VIEW", FB, WB1)).isFalse();
    }

    @Test void warehouseGrantCoversOnlyThatWarehouse() {
        var c = ctx(new ScopeGrantView("ORG_VIEW", "WAREHOUSE", WA1));
        assertThat(c.canWarehouse("ORG_VIEW", FA, WA1)).isTrue();
        assertThat(c.canWarehouse("ORG_VIEW", FA, WA2)).isFalse();
        assertThat(c.can("ORG_VIEW", FA)).isFalse();
        assertThat(c.factoryIds("ORG_VIEW")).isEmpty();
        assertThat(c.warehouseIds("ORG_VIEW")).containsExactly(WA1);
    }

    @Test void warehouseGrantDoesNotApplyWhenCallerClaimsWrongFactory() {
        var c = ctx(new ScopeGrantView("ORG_VIEW", "WAREHOUSE", WA1));
        assertThat(c.canWarehouse("ORG_VIEW", FB, WA1)).isFalse();
    }

    @Test void permissionMismatchGrantsNothing() {
        var c = ctx(new ScopeGrantView("ORG_VIEW", "ORG", null));
        assertThat(c.can("ORG_MANAGE", FA)).isFalse();
        assertThat(c.factoryIds("ORG_MANAGE")).isEmpty();
    }

    @Test void emptyContextGrantsNothing() {
        var c = ScopeContext.empty();
        assertThat(c.can("ORG_VIEW", FA)).isFalse();
        assertThat(c.permissions()).isEmpty();
    }

    @Test void permissionsListsEveryGrantedCode() {
        var c = ctx(new ScopeGrantView("ORG_VIEW", "FACTORY", FA), new ScopeGrantView("ORG_MANAGE", "FACTORY", FB));
        assertThat(c.permissions()).containsExactlyInAnyOrder("ORG_VIEW", "ORG_MANAGE");
    }

    @Test void orgWideOnlyForOrgScopeGrants() {
        var c = ctx(new ScopeGrantView("ORG_MANAGE", "ORG", null), new ScopeGrantView("ORG_VIEW", "FACTORY", FA));
        assertThat(c.isOrgWide("ORG_MANAGE")).isTrue();
        assertThat(c.isOrgWide("ORG_VIEW")).isFalse();
        assertThat(c.isOrgWide("STAFF_MANAGE")).isFalse();
    }
}
