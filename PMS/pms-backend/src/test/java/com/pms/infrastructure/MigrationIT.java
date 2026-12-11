package com.pms.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.pms.support.PostgresIT;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

class MigrationIT extends PostgresIT {

    @Autowired JdbcTemplate jdbc;

    private UUID insertOrg() {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into org.organization(id, code, name) values (?, ?, 'Org')", id, "O" + id.toString().substring(0, 8));
        return id;
    }

    @Test
    void factoryRequiresLegalEntity() {
        UUID org = insertOrg();
        assertThatThrownBy(() -> jdbc.update(
                "insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, null, 'F1', 'F')",
                UUID.randomUUID(), org)).isInstanceOf(DataAccessException.class);
    }

    @Test
    void staffProfileKeyedByIssuerAndSubject() {
        jdbc.update("insert into iam.staff_profile(id, identity_issuer, auth_subject, full_name) values (?, 'iss-a', 'sub-1', 'A')", UUID.randomUUID());
        jdbc.update("insert into iam.staff_profile(id, identity_issuer, auth_subject, full_name) values (?, 'iss-b', 'sub-1', 'A')", UUID.randomUUID());
        assertThatThrownBy(() -> jdbc.update(
                "insert into iam.staff_profile(id, identity_issuer, auth_subject, full_name) values (?, 'iss-a', 'sub-1', 'dup')",
                UUID.randomUUID())).isInstanceOf(DataAccessException.class);
    }

    @Test
    void orgGrantMustNotCarryScopeIdAndOthersMust() {
        UUID staff = UUID.randomUUID();
        jdbc.update("insert into iam.staff_profile(id, identity_issuer, auth_subject, full_name) values (?, 'iss', 'grant-test', 'G')", staff);
        UUID role = jdbc.queryForObject("select id from iam.role where code = 'VIEWER'", UUID.class);
        assertThatThrownBy(() -> jdbc.update(
                "insert into iam.staff_scope_grant(id, staff_profile_id, role_id, scope_type, scope_id) values (?, ?, ?, 'ORG', ?)",
                UUID.randomUUID(), staff, role, UUID.randomUUID())).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update(
                "insert into iam.staff_scope_grant(id, staff_profile_id, role_id, scope_type, scope_id) values (?, ?, ?, 'FACTORY', null)",
                UUID.randomUUID(), staff, role)).isInstanceOf(DataAccessException.class);
        jdbc.update("insert into iam.staff_scope_grant(id, staff_profile_id, role_id, scope_type) values (?, ?, ?, 'ORG')",
                UUID.randomUUID(), staff, role);
    }

    @Test
    void seedRolesCarryPermissions() {
        Integer n = jdbc.queryForObject(
                "select count(*) from iam.role_permission rp join iam.role r on r.id = rp.role_id where r.code = 'SUPER_ADMIN'", Integer.class);
        assertThat(n).isGreaterThanOrEqualTo(6);
    }

    @Test
    void auditLogIsAppendOnly() {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into audit.audit_log(id, action, entity_type) values (?, 'X', 'T')", id);
        assertThatThrownBy(() -> jdbc.update("update audit.audit_log set action = 'Y' where id = ?", id))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("delete from audit.audit_log where id = ?", id))
                .isInstanceOf(DataAccessException.class);
    }
}
