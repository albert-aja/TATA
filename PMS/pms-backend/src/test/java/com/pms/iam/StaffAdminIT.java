package com.pms.iam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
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
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@AutoConfigureMockMvc
@Import(TestDecoderConfig.class)
@TestPropertySource(properties = {
        "pms.bootstrap.admin-issuer=" + TestJwts.ISSUER, "pms.bootstrap.admin-subject=boot-admin"})
class StaffAdminIT extends PostgresIT {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired AdminBootstrap bootstrap;

    User adminOrg, viewerOrg, adminA;
    UUID factory;
    String tag;

    @BeforeEach
    void fixture() {
        tag = UUID.randomUUID().toString().substring(0, 8);
        UUID org = UUID.randomUUID(), le = UUID.randomUUID();
        factory = UUID.randomUUID();
        jdbc.update("insert into org.organization(id, code, name) values (?, ?, 'O')", org, "O" + tag);
        jdbc.update("insert into org.legal_entity(id, organization_id, code, name) values (?, ?, ?, 'LE')", le, org, "LE" + tag);
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'F')", factory, org, le, "F" + tag);
        adminOrg = TestUsers.create(jdbc, "SUPER_ADMIN", "ORG", null);
        viewerOrg = TestUsers.create(jdbc, "VIEWER", "ORG", null);
        adminA = TestUsers.create(jdbc, "SUPER_ADMIN", "FACTORY", factory);
    }

    private String staffBody(String subject) {
        return "{\"issuer\":\"" + TestJwts.ISSUER + "\",\"subject\":\"" + subject + "\",\"fullName\":\"New Person\",\"email\":\"n@x.test\"}";
    }

    private UUID createStaff(String subject) throws Exception {
        MvcResult r = mvc.perform(post("/api/v1/staff").header("Authorization", adminOrg.bearer())
                .contentType(MediaType.APPLICATION_JSON).content(staffBody(subject))).andExpect(status().isCreated()).andReturn();
        String body = r.getResponse().getContentAsString();
        return UUID.fromString(body.replaceAll(".*\"id\":\"([0-9a-f-]{36})\".*", "$1"));
    }

    @Test void orgWideAdminCreatesStaffAndItIsAudited() throws Exception {
        UUID id = createStaff("new-" + tag);
        assertThat(jdbc.queryForObject("select count(*) from audit.audit_log where action = 'STAFF_CREATED' and entity_id = ?", Integer.class, id)).isEqualTo(1);
    }

    @Test void duplicateIssuerSubjectIs409AndOnlyOneRowExists() throws Exception {
        createStaff("dup-" + tag);
        mvc.perform(post("/api/v1/staff").header("Authorization", adminOrg.bearer())
                .contentType(MediaType.APPLICATION_JSON).content(staffBody("dup-" + tag))).andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("select count(*) from iam.staff_profile where auth_subject = ?", Integer.class, "dup-" + tag)).isEqualTo(1);
    }

    @Test void withoutStaffManageIs403() throws Exception {
        mvc.perform(post("/api/v1/staff").header("Authorization", viewerOrg.bearer())
                .contentType(MediaType.APPLICATION_JSON).content(staffBody("x-" + tag))).andExpect(status().isForbidden());
    }

    @Test void staffManageScopedToOneFactoryIsNotEnoughBecauseProfilesAreOrgWide() throws Exception {
        mvc.perform(post("/api/v1/staff").header("Authorization", adminA.bearer())
                .contentType(MediaType.APPLICATION_JSON).content(staffBody("y-" + tag))).andExpect(status().isForbidden());
    }

    private String grantBody(String role, String type, UUID scopeId) {
        return "{\"roleCode\":\"" + role + "\",\"scopeType\":\"" + type + "\",\"scopeId\":" + (scopeId == null ? "null" : "\"" + scopeId + "\"") + ",\"reason\":\"test\"}";
    }

    @Test void grantOnExistingFactoryCreatesRowAndAudit() throws Exception {
        UUID staff = createStaff("g1-" + tag);
        mvc.perform(post("/api/v1/staff/" + staff + "/grants").header("Authorization", adminOrg.bearer())
                .contentType(MediaType.APPLICATION_JSON).content(grantBody("FACTORY_MANAGER", "FACTORY", factory)))
           .andExpect(status().isCreated()).andExpect(jsonPath("$.id").exists());
        assertThat(jdbc.queryForObject("select count(*) from iam.staff_scope_grant where staff_profile_id = ?", Integer.class, staff)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from audit.audit_log where action = 'GRANT_CREATED' and entity_type = 'staff_scope_grant'", Integer.class)).isGreaterThanOrEqualTo(1);
    }

    @Test void grantForNonExistentFactoryIs404AndLeavesNoRow() throws Exception {
        UUID staff = createStaff("g2-" + tag);
        mvc.perform(post("/api/v1/staff/" + staff + "/grants").header("Authorization", adminOrg.bearer())
                .contentType(MediaType.APPLICATION_JSON).content(grantBody("FACTORY_MANAGER", "FACTORY", UUID.randomUUID())))
           .andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("select count(*) from iam.staff_scope_grant where staff_profile_id = ?", Integer.class, staff)).isZero();
    }

    @Test void orgGrantWithScopeIdIs422AndUnknownRoleIs404() throws Exception {
        UUID staff = createStaff("g3-" + tag);
        mvc.perform(post("/api/v1/staff/" + staff + "/grants").header("Authorization", adminOrg.bearer())
                .contentType(MediaType.APPLICATION_JSON).content(grantBody("VIEWER", "ORG", factory))).andExpect(status().isUnprocessableEntity());
        mvc.perform(post("/api/v1/staff/" + staff + "/grants").header("Authorization", adminOrg.bearer())
                .contentType(MediaType.APPLICATION_JSON).content(grantBody("NO_SUCH_ROLE", "ORG", null))).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("select count(*) from iam.staff_scope_grant where staff_profile_id = ?", Integer.class, staff)).isZero();
    }

    @Test void revokingGrantSetsRevokedAtAndIsAudited() throws Exception {
        UUID staff = createStaff("g4-" + tag);
        MvcResult r = mvc.perform(post("/api/v1/staff/" + staff + "/grants").header("Authorization", adminOrg.bearer())
                .contentType(MediaType.APPLICATION_JSON).content(grantBody("VIEWER", "ORG", null))).andExpect(status().isCreated()).andReturn();
        UUID grant = UUID.fromString(r.getResponse().getContentAsString().replaceAll(".*\"id\":\"([0-9a-f-]{36})\".*", "$1"));
        mvc.perform(delete("/api/v1/staff/" + staff + "/grants/" + grant).header("Authorization", adminOrg.bearer()))
           .andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("select revoked_at is not null from iam.staff_scope_grant where id = ?", Boolean.class, grant)).isTrue();
        assertThat(jdbc.queryForObject("select count(*) from audit.audit_log where action = 'GRANT_REVOKED' and entity_id = ?", Integer.class, grant)).isEqualTo(1);
    }

    @Test void bootstrapAdminIsCreatedOnceWithOrgSuperAdminGrant() throws Exception {
        bootstrap.run(null);
        bootstrap.run(null);
        Integer profiles = jdbc.queryForObject("select count(*) from iam.staff_profile where auth_subject = 'boot-admin'", Integer.class);
        Integer grants = jdbc.queryForObject("""
                select count(*) from iam.staff_scope_grant g join iam.staff_profile p on p.id = g.staff_profile_id
                join iam.role r on r.id = g.role_id where p.auth_subject = 'boot-admin' and r.code = 'SUPER_ADMIN' and g.scope_type = 'ORG'""", Integer.class);
        assertThat(profiles).isEqualTo(1);
        assertThat(grants).isEqualTo(1);
    }
}
