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
class BinApiIT extends PostgresIT {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    UUID fa, fb, wa1, wa2, wb1;
    User adminA, mgrA, whA1;

    @BeforeEach
    void fixture() {
        String tag = UUID.randomUUID().toString().substring(0, 8);
        UUID org = UUID.randomUUID(), le = UUID.randomUUID();
        jdbc.update("insert into org.organization(id, code, name) values (?, ?, 'O')", org, "OBN" + tag);
        jdbc.update("insert into org.legal_entity(id, organization_id, code, name) values (?, ?, ?, 'LE')", le, org, "LBN" + tag);
        fa = factory(org, le, "FA" + tag);
        fb = factory(org, le, "FB" + tag);
        wa1 = warehouse(fa, "A1");
        wa2 = warehouse(fa, "A2");
        wb1 = warehouse(fb, "B1");
        adminA = TestUsers.create(jdbc, "SUPER_ADMIN", "FACTORY", fa);
        mgrA = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fa);
        whA1 = TestUsers.create(jdbc, "VIEWER", "WAREHOUSE", wa1);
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

    private org.springframework.test.web.servlet.ResultActions create(User u, UUID warehouse, String body) throws Exception {
        return mvc.perform(post("/api/v1/warehouses/" + warehouse + "/bins").header("Authorization", u.bearer()).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static final String BIN = "{\"code\":\"R1-A-01\",\"zone\":\"Z1\",\"aisle\":\"A\",\"rack\":\"R1\",\"level\":\"1\",\"position\":\"01\",\"binType\":\"SHELF\"}";

    @Test void managerCreatesABinAndItIsVisibleToFactoryAndWarehouseScopedViewers() throws Exception {
        create(adminA, wa1, BIN).andExpect(status().isCreated()).andExpect(jsonPath("$.code").value("R1-A-01")).andExpect(jsonPath("$.warehouseId").value(wa1.toString()));
        mvc.perform(get("/api/v1/warehouses/" + wa1 + "/bins").header("Authorization", mgrA.bearer())).andExpect(status().isOk()).andExpect(jsonPath("$[*].code", hasItem("R1-A-01")));
        mvc.perform(get("/api/v1/warehouses/" + wa1 + "/bins").header("Authorization", whA1.bearer())).andExpect(status().isOk()).andExpect(jsonPath("$[*].code", hasItem("R1-A-01")));
        assertThat(jdbc.queryForObject("select count(*) from audit.audit_log where action = 'BIN_CREATED' and factory_id = ?", Integer.class, fa)).isEqualTo(1);
    }

    @Test void siblingAndForeignWarehousesAreInvisible() throws Exception {
        create(adminA, wa2, BIN).andExpect(status().isCreated());
        mvc.perform(get("/api/v1/warehouses/" + wa2 + "/bins").header("Authorization", whA1.bearer())).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/warehouses/" + wb1 + "/bins").header("Authorization", mgrA.bearer())).andExpect(status().isNotFound());
        create(adminA, wb1, BIN).andExpect(status().isNotFound());
    }

    @Test void viewingIsNotEnoughToCreate() throws Exception {
        create(mgrA, wa1, BIN).andExpect(status().isForbidden());
        create(whA1, wa1, BIN).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/warehouses/" + wa1 + "/bins").header("Authorization", mgrA.bearer())).andExpect(jsonPath("$[*].code", not(hasItem("R1-A-01"))));
    }

    @Test void duplicateCodeInTheSameWarehouseIs409ButAnotherWarehouseMayReuseIt() throws Exception {
        create(adminA, wa1, BIN).andExpect(status().isCreated());
        create(adminA, wa1, BIN).andExpect(status().isConflict());
        create(adminA, wa2, BIN).andExpect(status().isCreated());
    }

    @Test void blankCodeIs400() throws Exception {
        create(adminA, wa1, "{\"code\":\" \"}").andExpect(status().isBadRequest());
    }
}
