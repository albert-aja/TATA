package com.pms.org;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

@AutoConfigureMockMvc
@Import(TestDecoderConfig.class)
class OrgScopeIsolationIT extends PostgresIT {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    UUID le, fa, fb, wa1, wa2, wb1;
    User adminOrg, mgrA, whA1, adminA;

    @BeforeEach
    void fixture() {
        String tag = UUID.randomUUID().toString().substring(0, 8);
        UUID org = UUID.randomUUID();
        le = UUID.randomUUID();
        jdbc.update("insert into org.organization(id, code, name) values (?, ?, 'O')", org, "O" + tag);
        jdbc.update("insert into org.legal_entity(id, organization_id, code, name) values (?, ?, ?, 'LE')", le, org, "LE" + tag);
        fa = factory(org, "FA" + tag);
        fb = factory(org, "FB" + tag);
        wa1 = warehouse(fa, "A1");
        wa2 = warehouse(fa, "A2");
        wb1 = warehouse(fb, "B1");
        adminOrg = TestUsers.create(jdbc, "SUPER_ADMIN", "ORG", null);
        mgrA = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fa);
        adminA = TestUsers.create(jdbc, "SUPER_ADMIN", "FACTORY", fa);
        whA1 = TestUsers.create(jdbc, "VIEWER", "WAREHOUSE", wa1);
    }

    private UUID factory(UUID org, String code) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'F')", id, org, le, code);
        return id;
    }

    private UUID warehouse(UUID factory, String code) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into org.warehouse(id, factory_id, code, name) values (?, ?, ?, 'W')", id, factory, code);
        return id;
    }

    @Test void orgWideAdminSeesEveryFactory() throws Exception {
        mvc.perform(get("/api/v1/factories").header("Authorization", adminOrg.bearer()))
           .andExpect(status().isOk())
           .andExpect(jsonPath("$[*].id", hasItem(fa.toString())))
           .andExpect(jsonPath("$[*].id", hasItem(fb.toString())));
    }

    @Test void factoryManagerListsOnlyOwnFactory() throws Exception {
        mvc.perform(get("/api/v1/factories").header("Authorization", mgrA.bearer()))
           .andExpect(status().isOk())
           .andExpect(jsonPath("$[*].id", hasItem(fa.toString())))
           .andExpect(jsonPath("$[*].id", not(hasItem(fb.toString()))));
    }

    @Test void outOfScopeFactoryIs404NotForbidden() throws Exception {
        mvc.perform(get("/api/v1/factories/" + fb).header("Authorization", mgrA.bearer())).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/factories/" + fa).header("Authorization", mgrA.bearer())).andExpect(status().isOk());
    }

    @Test void warehouseInAnotherFactoryByIdIs404AndAbsentFromLists() throws Exception {
        mvc.perform(get("/api/v1/warehouses/" + wb1).header("Authorization", mgrA.bearer())).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/warehouses").header("Authorization", mgrA.bearer()))
           .andExpect(jsonPath("$[*].id", hasItem(wa1.toString())))
           .andExpect(jsonPath("$[*].id", hasItem(wa2.toString())))
           .andExpect(jsonPath("$[*].id", not(hasItem(wb1.toString()))));
        mvc.perform(get("/api/v1/factories/" + fb + "/warehouses").header("Authorization", mgrA.bearer())).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/factories/" + fa + "/warehouses").header("Authorization", mgrA.bearer()))
           .andExpect(jsonPath("$[*].id", hasItem(wa2.toString())))
           .andExpect(jsonPath("$[*].id", not(hasItem(wb1.toString()))));
    }

    @Test void warehouseScopedUserSeesOnlyThatWarehouse() throws Exception {
        mvc.perform(get("/api/v1/warehouses").header("Authorization", whA1.bearer()))
           .andExpect(jsonPath("$[*].id", hasItem(wa1.toString())))
           .andExpect(jsonPath("$[*].id", not(hasItem(wa2.toString()))))
           .andExpect(jsonPath("$[*].id", not(hasItem(wb1.toString()))));
        mvc.perform(get("/api/v1/warehouses/" + wa2).header("Authorization", whA1.bearer())).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/warehouses/" + wa1).header("Authorization", whA1.bearer())).andExpect(status().isOk());
        mvc.perform(get("/api/v1/factories/" + fa).header("Authorization", whA1.bearer())).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/factories/" + fa + "/warehouses").header("Authorization", whA1.bearer()))
           .andExpect(jsonPath("$[*].id", hasItem(wa1.toString())))
           .andExpect(jsonPath("$[*].id", not(hasItem(wa2.toString()))));
    }

    @Test void revokedGrantStopsAccessImmediately() throws Exception {
        jdbc.update("update iam.staff_scope_grant set revoked_at = now() where id = ?", mgrA.grantId());
        // no effective grant left => no authority at all => 403 on the endpoint itself (nothing is returned)
        mvc.perform(get("/api/v1/factories/" + fa).header("Authorization", mgrA.bearer())).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/factories").header("Authorization", mgrA.bearer())).andExpect(status().isForbidden());
    }

    @Test void expiredGrantStopsAccess() throws Exception {
        jdbc.update("update iam.staff_scope_grant set valid_from = now() - interval '2 days', valid_to = now() - interval '1 day' where id = ?", mgrA.grantId());
        mvc.perform(get("/api/v1/factories/" + fa).header("Authorization", mgrA.bearer())).andExpect(status().isForbidden());
    }

    @Test void creatingWarehouseNeedsManagePermissionInThatFactory() throws Exception {
        String body = "{\"code\":\"N1\",\"name\":\"New\",\"type\":\"RAW\"}";
        // viewer-level manager cannot create (can see the factory, lacks ORG_MANAGE) -> 403
        mvc.perform(post("/api/v1/factories/" + fa + "/warehouses").header("Authorization", mgrA.bearer())
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        // admin scoped to A can create in A, and cannot even see B -> 404
        mvc.perform(post("/api/v1/factories/" + fa + "/warehouses").header("Authorization", adminA.bearer())
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated());
        mvc.perform(post("/api/v1/factories/" + fb + "/warehouses").header("Authorization", adminA.bearer())
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isNotFound());
        Integer audits = jdbc.queryForObject(
                "select count(*) from audit.audit_log where action = 'WAREHOUSE_CREATED' and factory_id = ?", Integer.class, fa);
        assertThat(audits).isEqualTo(1);
    }

    @Test void factoryCreationRequiresOrgWideManage() throws Exception {
        String body = "{\"legalEntityId\":\"" + le + "\",\"code\":\"NF" + UUID.randomUUID().toString().substring(0, 6) + "\",\"name\":\"N\"}";
        mvc.perform(post("/api/v1/factories").header("Authorization", adminA.bearer())
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/factories").header("Authorization", adminOrg.bearer())
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated());
    }

    @Test void factoryCreationWithUnknownLegalEntityIs404AndLeavesNoRow() throws Exception {
        String code = "ZZ" + UUID.randomUUID().toString().substring(0, 6);
        String body = "{\"legalEntityId\":\"" + UUID.randomUUID() + "\",\"code\":\"" + code + "\",\"name\":\"N\"}";
        mvc.perform(post("/api/v1/factories").header("Authorization", adminOrg.bearer())
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("select count(*) from org.factory where code = ?", Integer.class, code)).isZero();
    }
}
