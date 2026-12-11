package com.pms.iam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.pms.support.PostgresIT;
import com.pms.support.TestDecoderConfig;
import com.pms.support.TestJwts;
import com.pms.support.TestUsers;
import com.pms.support.TestUsers.User;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@AutoConfigureMockMvc
@Import(TestDecoderConfig.class)
class MeAndStaffReadIT extends PostgresIT {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    User adminOrg, adminA, mgrA, target;
    UUID factory;
    String factoryName;

    @BeforeEach
    void fixture() {
        String tag = UUID.randomUUID().toString().substring(0, 8);
        UUID org = UUID.randomUUID(), le = UUID.randomUUID();
        factory = UUID.randomUUID();
        factoryName = "Factory " + tag;
        jdbc.update("insert into org.organization(id, code, name) values (?, ?, 'O')", org, "O" + tag);
        jdbc.update("insert into org.legal_entity(id, organization_id, code, name) values (?, ?, ?, 'LE')", le, org, "LE" + tag);
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, ?)", factory, org, le, "F" + tag, factoryName);
        adminOrg = TestUsers.create(jdbc, "SUPER_ADMIN", "ORG", null);
        adminA = TestUsers.create(jdbc, "SUPER_ADMIN", "FACTORY", factory);
        mgrA = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", factory);
        target = TestUsers.create(jdbc, "VIEWER", "ORG", null);
    }

    @Test void meReturnsPermissionsAndGrantsWithScopeNames() throws Exception {
        mvc.perform(get("/api/v1/me").header("Authorization", mgrA.bearer()))
           .andExpect(status().isOk())
           .andExpect(jsonPath("$.staffProfileId").value(mgrA.profileId().toString()))
           .andExpect(jsonPath("$.permissions", hasItem("ORG_VIEW")))
           .andExpect(jsonPath("$.grants[0].roleCode").value("FACTORY_MANAGER"))
           .andExpect(jsonPath("$.grants[0].scopeType").value("FACTORY"))
           .andExpect(jsonPath("$.grants[0].scopeName").value(factoryName));
    }

    @Test void meExcludesRevokedGrantsButStillAuthenticates() throws Exception {
        jdbc.update("update iam.staff_scope_grant set revoked_at = now() where id = ?", mgrA.grantId());
        mvc.perform(get("/api/v1/me").header("Authorization", mgrA.bearer()))
           .andExpect(status().isOk()).andExpect(jsonPath("$.permissions", hasSize(0))).andExpect(jsonPath("$.grants", hasSize(0)));
    }

    @Test void staffAndRolesListsNeedOrgWideStaffView() throws Exception {
        mvc.perform(get("/api/v1/staff").header("Authorization", adminA.bearer())).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/roles").header("Authorization", adminA.bearer())).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/staff").header("Authorization", adminOrg.bearer()))
           .andExpect(status().isOk()).andExpect(jsonPath("$[*].id", hasItem(target.profileId().toString())));
        mvc.perform(get("/api/v1/roles").header("Authorization", adminOrg.bearer()))
           .andExpect(status().isOk())
           .andExpect(jsonPath("$[?(@.code=='SUPER_ADMIN')].permissions[0]").exists());
    }

    @Test void grantsListIncludesRevokedGrantsWithRevokedAt() throws Exception {
        jdbc.update("update iam.staff_scope_grant set revoked_at = now() where id = ?", target.grantId());
        mvc.perform(get("/api/v1/staff/" + target.profileId() + "/grants").header("Authorization", adminOrg.bearer()))
           .andExpect(status().isOk())
           .andExpect(jsonPath("$[0].id").value(target.grantId().toString()))
           .andExpect(jsonPath("$[0].revokedAt").exists());
        mvc.perform(get("/api/v1/staff/" + UUID.randomUUID() + "/grants").header("Authorization", adminOrg.bearer()))
           .andExpect(status().isNotFound());
    }

    @Test void deactivatedProfileGetsTokenRejectedUntilReactivated() throws Exception {
        mvc.perform(get("/api/v1/me").header("Authorization", target.bearer())).andExpect(status().isOk());
        mvc.perform(post("/api/v1/staff/" + target.profileId() + "/deactivate").header("Authorization", adminOrg.bearer()))
           .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("INACTIVE"));
        mvc.perform(get("/api/v1/me").header("Authorization", target.bearer())).andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("select count(*) from audit.audit_log where action = 'STAFF_DEACTIVATED' and entity_id = ?",
                Integer.class, target.profileId())).isEqualTo(1);
        mvc.perform(post("/api/v1/staff/" + target.profileId() + "/activate").header("Authorization", adminOrg.bearer()))
           .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACTIVE"));
        mvc.perform(get("/api/v1/me").header("Authorization", target.bearer())).andExpect(status().isOk());
    }

    @Test void deactivatingYourOwnProfileIsRejectedAndChangesNothing() throws Exception {
        mvc.perform(post("/api/v1/staff/" + adminOrg.profileId() + "/deactivate").header("Authorization", adminOrg.bearer()))
           .andExpect(status().isUnprocessableEntity());
        assertThat(jdbc.queryForObject("select status from iam.staff_profile where id = ?", String.class, adminOrg.profileId())).isEqualTo("ACTIVE");
    }

    @Test void deactivatingUnknownProfileIs404AndNeedsOrgWideManage() throws Exception {
        mvc.perform(post("/api/v1/staff/" + UUID.randomUUID() + "/deactivate").header("Authorization", adminOrg.bearer())).andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/staff/" + target.profileId() + "/deactivate").header("Authorization", adminA.bearer())).andExpect(status().isForbidden());
    }

    @Test void meReportsWhichPermissionsAreOrganizationWide() throws Exception {
        mvc.perform(get("/api/v1/me").header("Authorization", adminOrg.bearer()))
           .andExpect(status().isOk()).andExpect(jsonPath("$.orgWidePermissions", hasItem("STAFF_VIEW")));
        // SUPER_ADMIN limited to one factory has the permission but not organization-wide
        mvc.perform(get("/api/v1/me").header("Authorization", adminA.bearer()))
           .andExpect(status().isOk())
           .andExpect(jsonPath("$.permissions", hasItem("STAFF_VIEW")))
           .andExpect(jsonPath("$.orgWidePermissions", hasSize(0)));
    }
}
