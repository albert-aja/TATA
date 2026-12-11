package com.pms.platform.scope;

import static org.assertj.core.api.Assertions.assertThat;

import com.pms.support.PostgresIT;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class ScopeServiceIT extends PostgresIT {

    @Autowired ScopeService scopeService;
    @Autowired JdbcTemplate jdbc;

    UUID staff = UUID.randomUUID(), factoryA, factoryB, whA1, whA2, viewer;

    @BeforeEach
    void fixture() {
        UUID org = UUID.randomUUID(), le = UUID.randomUUID();
        String tag = UUID.randomUUID().toString().substring(0, 8);
        jdbc.update("insert into org.organization(id, code, name) values (?, ?, 'O')", org, "O" + tag);
        jdbc.update("insert into org.legal_entity(id, organization_id, code, name) values (?, ?, ?, 'LE')", le, org, "LE" + tag);
        factoryA = factory(org, le, "A" + tag);
        factoryB = factory(org, le, "B" + tag);
        whA1 = warehouse(factoryA, "W1");
        whA2 = warehouse(factoryA, "W2");
        jdbc.update("insert into iam.staff_profile(id, identity_issuer, auth_subject, full_name) values (?, 'iss', ?, 'S')", staff, "s" + tag);
        viewer = jdbc.queryForObject("select id from iam.role where code = 'VIEWER'", UUID.class);
    }

    private UUID factory(UUID org, UUID le, String code) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'F')", id, org, le, code);
        return id;
    }

    private UUID warehouse(UUID factory, String code) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into org.warehouse(id, factory_id, code, name) values (?, ?, ?, 'W')", id, factory, code);
        return id;
    }

    private void grant(String scopeType, UUID scopeId, String validFrom, String validTo, boolean revoked) {
        jdbc.update("""
                insert into iam.staff_scope_grant(id, staff_profile_id, role_id, scope_type, scope_id, valid_from, valid_to, revoked_at)
                values (?, ?, ?, ?, ?, %s, %s, %s)""".formatted(
                validFrom == null ? "null" : "now() + interval '" + validFrom + "'",
                validTo == null ? "null" : "now() + interval '" + validTo + "'",
                revoked ? "now()" : "null"),
                UUID.randomUUID(), staff, viewer, scopeType, scopeId);
    }

    @Test void activeFactoryGrantIsEffective() {
        grant("FACTORY", factoryA, null, null, false);
        var c = scopeService.contextFor(staff);
        assertThat(c.can("ORG_VIEW", factoryA)).isTrue();
        assertThat(c.can("ORG_VIEW", factoryB)).isFalse();
    }

    @Test void expiredGrantIsNotEffective() {
        grant("FACTORY", factoryA, "-2 days", "-1 day", false);
        assertThat(scopeService.contextFor(staff).can("ORG_VIEW", factoryA)).isFalse();
    }

    @Test void notYetValidGrantIsNotEffective() {
        grant("FACTORY", factoryA, "1 day", null, false);
        assertThat(scopeService.contextFor(staff).can("ORG_VIEW", factoryA)).isFalse();
    }

    @Test void revokedGrantIsNotEffective() {
        grant("FACTORY", factoryA, null, null, true);
        assertThat(scopeService.contextFor(staff).can("ORG_VIEW", factoryA)).isFalse();
    }

    @Test void warehouseGrantCoversOnlyItsWarehouse() {
        grant("WAREHOUSE", whA1, null, null, false);
        var c = scopeService.contextFor(staff);
        assertThat(c.canWarehouse("ORG_VIEW", factoryA, whA1)).isTrue();
        assertThat(c.canWarehouse("ORG_VIEW", factoryA, whA2)).isFalse();
        assertThat(c.can("ORG_VIEW", factoryA)).isFalse();
    }

    @Test void orgGrantCoversNewlyCreatedFactories() {
        grant("ORG", null, null, null, false);
        assertThat(scopeService.contextFor(staff).can("ORG_VIEW", factoryB)).isTrue();
    }
}
