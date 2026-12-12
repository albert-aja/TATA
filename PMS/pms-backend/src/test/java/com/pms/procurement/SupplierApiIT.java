package com.pms.procurement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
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
import org.springframework.test.web.servlet.ResultActions;

@AutoConfigureMockMvc
@Import(TestDecoderConfig.class)
class SupplierApiIT extends PostgresIT {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    User admin, factoryMgr, viewer, nobody;
    String tag;

    @BeforeEach
    void fixture() {
        tag = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID org = UUID.randomUUID(), le = UUID.randomUUID(), f = UUID.randomUUID();
        jdbc.update("insert into org.organization(id, code, name) values (?, ?, 'O')", org, "OS" + tag);
        jdbc.update("insert into org.legal_entity(id, organization_id, code, name) values (?, ?, ?, 'LE')", le, org, "LS" + tag);
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'F')", f, org, le, "FS" + tag);
        admin = TestUsers.create(jdbc, "SUPER_ADMIN", "ORG", null);
        factoryMgr = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", f);
        viewer = TestUsers.create(jdbc, "VIEWER", "FACTORY", f);
    }

    private ResultActions create(User u, String code, String name) throws Exception {
        return mvc.perform(post("/api/v1/suppliers").header("Authorization", u.bearer()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"" + code + "\",\"name\":\"" + name + "\",\"contact\":\"a@b.c\"}"));
    }

    private UUID created(String code) throws Exception {
        String json = create(admin, code, "Acme").andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(json.replaceAll(".*?\"id\":\"([0-9a-f-]{36})\".*", "$1"));
    }

    @Test void adminCreatesUppercasesAndDuplicateCodeIsRejected() throws Exception {
        create(admin, "sup" + tag, "Acme Ltd").andExpect(status().isCreated()).andExpect(jsonPath("$.code").value("SUP" + tag)).andExpect(jsonPath("$.active").value(true));
        create(admin, "SUP" + tag, "Other").andExpect(status().isConflict()).andExpect(jsonPath("$.message", containsString("already exists")));
        assertThat(jdbc.queryForObject("select count(*) from audit.audit_log where action = 'SUPPLIER_CREATED' and after_state::text like ?", Integer.class, "%SUP" + tag + "%")).isEqualTo(1);
    }

    @Test void validationRejectsBadInput() throws Exception {
        create(admin, "", "X").andExpect(status().isBadRequest());
        create(admin, "BAD CODE", "X").andExpect(status().isBadRequest());
        create(admin, "C" + tag, "").andExpect(status().isBadRequest());
        create(admin, "C".repeat(31), "X").andExpect(status().isBadRequest());
    }

    @Test void managingSuppliersNeedsOrganizationWidePermission() throws Exception {
        create(factoryMgr, "FM" + tag, "X").andExpect(status().isForbidden());
        create(viewer, "VW" + tag, "X").andExpect(status().isForbidden());
        UUID id = created("OK" + tag);
        mvc.perform(post("/api/v1/suppliers/" + id + "/deactivate").header("Authorization", factoryMgr.bearer())).andExpect(status().isForbidden());
    }

    @Test void anyProcViewerCanReadAndFilter() throws Exception {
        UUID a = created("ACT" + tag), b = created("OFF" + tag);
        mvc.perform(post("/api/v1/suppliers/" + b + "/deactivate").header("Authorization", admin.bearer())).andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false));
        mvc.perform(get("/api/v1/suppliers").header("Authorization", viewer.bearer())).andExpect(status().isOk()).andExpect(jsonPath("$[*].code", hasItem("ACT" + tag)));
        mvc.perform(get("/api/v1/suppliers").param("active", "true").header("Authorization", factoryMgr.bearer()))
           .andExpect(jsonPath("$[*].code", hasItem("ACT" + tag))).andExpect(jsonPath("$[*].code", not(hasItem("OFF" + tag))));
        mvc.perform(get("/api/v1/suppliers/" + a).header("Authorization", viewer.bearer())).andExpect(status().isOk());
        mvc.perform(get("/api/v1/suppliers/" + UUID.randomUUID()).header("Authorization", viewer.bearer())).andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/suppliers/" + b + "/activate").header("Authorization", admin.bearer())).andExpect(jsonPath("$.active").value(true));
    }

    @Test void staleVersionIsAConflict() throws Exception {
        UUID id = created("UP" + tag);
        mvc.perform(put("/api/v1/suppliers/" + id).header("Authorization", admin.bearer()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"New name\",\"version\":0}")).andExpect(status().isOk()).andExpect(jsonPath("$.name").value("New name")).andExpect(jsonPath("$.version").value(1));
        mvc.perform(put("/api/v1/suppliers/" + id).header("Authorization", admin.bearer()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Late\",\"version\":0}")).andExpect(status().isConflict());
    }
}
