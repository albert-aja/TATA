package com.pms.iam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.pms.support.PostgresIT;
import com.pms.support.TestDecoderConfig;
import com.pms.support.TestUsers;
import com.pms.support.TestUsers.User;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

/** Nobody may be able to remove the last organization-wide administrator (recovery would need manual DB edits). */
@AutoConfigureMockMvc
@Import(TestDecoderConfig.class)
class LastAdminIT extends PostgresIT {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    User adminA, adminB;

    @BeforeEach
    void fixture() {
        adminA = TestUsers.create(jdbc, "SUPER_ADMIN", "ORG", null);
        adminB = TestUsers.create(jdbc, "SUPER_ADMIN", "ORG", null);
        // make A and B the only holders of an effective ORG-scope SCOPE_GRANT
        jdbc.update("update iam.staff_scope_grant set revoked_at = now() where revoked_at is null and id not in (?, ?)", adminA.grantId(), adminB.grantId());
    }

    private boolean revoked(UUID grantId) {
        return jdbc.queryForObject("select revoked_at is not null from iam.staff_scope_grant where id = ?", Boolean.class, grantId);
    }

    @Test void revokingTheLastOrgAdminGrantIsRejected() throws Exception {
        mvc.perform(delete("/api/v1/staff/" + adminB.profileId() + "/grants/" + adminB.grantId()).header("Authorization", adminA.bearer()))
           .andExpect(status().isNoContent());
        mvc.perform(delete("/api/v1/staff/" + adminA.profileId() + "/grants/" + adminA.grantId()).header("Authorization", adminA.bearer()))
           .andExpect(status().isUnprocessableEntity());
        assertThat(revoked(adminA.grantId())).isFalse();
    }

    @Test void revokingYourOwnGrantIsAllowedWhileAnotherAdminExists() throws Exception {
        mvc.perform(delete("/api/v1/staff/" + adminA.profileId() + "/grants/" + adminA.grantId()).header("Authorization", adminA.bearer()))
           .andExpect(status().isNoContent());
        assertThat(revoked(adminA.grantId())).isTrue();
    }

    @Test void revokingANonAdminGrantIsNeverBlocked() throws Exception {
        UUID factory = null; // ORG-scope viewer grant of someone else: not an administrator grant
        User viewer = TestUsers.create(jdbc, "VIEWER", "ORG", factory);
        jdbc.update("update iam.staff_scope_grant set revoked_at = now() where id = ?", adminB.grantId());
        mvc.perform(delete("/api/v1/staff/" + viewer.profileId() + "/grants/" + viewer.grantId()).header("Authorization", adminA.bearer()))
           .andExpect(status().isNoContent());
        assertThat(revoked(viewer.grantId())).isTrue();
    }

    @Test void deactivatingTheLastOrgAdminIsRejectedEvenByAnotherStaffManager() throws Exception {
        UUID role = UUID.randomUUID();
        jdbc.update("insert into iam.role(id, code, name) values (?, ?, 'Staff only')", role, "STAFF_ONLY_" + role.toString().substring(0, 6));
        jdbc.update("insert into iam.role_permission(role_id, permission_code) values (?, 'STAFF_MANAGE')", role);
        UUID manager = UUID.randomUUID(), grant = UUID.randomUUID();
        String subject = "mgr-" + manager;
        jdbc.update("insert into iam.staff_profile(id, identity_issuer, auth_subject, full_name) values (?, ?, ?, 'M')", manager, com.pms.support.TestJwts.ISSUER, subject);
        jdbc.update("insert into iam.staff_scope_grant(id, staff_profile_id, role_id, scope_type) values (?, ?, ?, 'ORG')", grant, manager, role);
        String managerBearer = "Bearer " + com.pms.support.TestJwts.token(com.pms.support.TestJwts.ISSUER, subject, "staff");
        jdbc.update("update iam.staff_scope_grant set revoked_at = now() where id = ?", adminB.grantId());

        mvc.perform(post("/api/v1/staff/" + adminA.profileId() + "/deactivate").header("Authorization", managerBearer))
           .andExpect(status().isUnprocessableEntity());
        assertThat(jdbc.queryForObject("select status from iam.staff_profile where id = ?", String.class, adminA.profileId())).isEqualTo("ACTIVE");
        // another administrator can still be deactivated while A remains
        jdbc.update("update iam.staff_scope_grant set revoked_at = null where id = ?", adminB.grantId());
        mvc.perform(post("/api/v1/staff/" + adminB.profileId() + "/deactivate").header("Authorization", managerBearer))
           .andExpect(status().isOk());
    }
}
