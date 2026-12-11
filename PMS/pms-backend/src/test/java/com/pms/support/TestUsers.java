package com.pms.support;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/** Creates a staff profile with one grant and returns a matching bearer header value. */
public final class TestUsers {

    private TestUsers() { }

    public record User(UUID profileId, UUID grantId, String subject) {
        public String bearer() {
            return "Bearer " + TestJwts.token(TestJwts.ISSUER, subject, "staff");
        }
    }

    public static User create(JdbcTemplate jdbc, String roleCode, String scopeType, UUID scopeId) {
        UUID profile = UUID.randomUUID(), grant = UUID.randomUUID();
        String subject = "u-" + UUID.randomUUID();
        jdbc.update("insert into iam.staff_profile(id, identity_issuer, auth_subject, full_name) values (?, ?, ?, 'T')",
                profile, TestJwts.ISSUER, subject);
        UUID role = jdbc.queryForObject("select id from iam.role where code = ?", UUID.class, roleCode);
        jdbc.update("insert into iam.staff_scope_grant(id, staff_profile_id, role_id, scope_type, scope_id) values (?, ?, ?, ?, ?)",
                grant, profile, role, scopeType, scopeId);
        return new User(profile, grant, subject);
    }
}
