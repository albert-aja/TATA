package com.pms.wo;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pms.support.PostgresIT;
import com.pms.support.TestDecoderConfig;
import com.pms.support.TestUsers;
import com.pms.support.TestUsers.User;
import java.time.LocalDate;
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
class ProductionPlanIsolationIT extends PostgresIT {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    UUID fa, fb, itemId;
    User mgrA, mgrB, viewerA, plannerNoWoManage;

    @BeforeEach
    void fixture() {
        String tag = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID org = UUID.randomUUID(), le = UUID.randomUUID();
        jdbc.update("insert into org.organization(id, code, name) values (?, ?, 'O')", org, "OPI" + tag);
        jdbc.update("insert into org.legal_entity(id, organization_id, code, name) values (?, ?, ?, 'LE')", le, org, "LPI" + tag);
        fa = UUID.randomUUID();
        fb = UUID.randomUUID();
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'FA')", fa, org, le, "FPA" + tag);
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'FB')", fb, org, le, "FPB" + tag);

        itemId = UUID.randomUUID();
        jdbc.update("insert into item.item(id, code, name, kind, base_uom, status) values (?, ?, 'Item', 'FINISHED_GOOD', 'PCS', 'ACTIVE')",
                itemId, "PPI-" + tag);
        jdbc.update("insert into item.item_factory(id, item_id, factory_id, active) values (?, ?, ?, true)", UUID.randomUUID(), itemId, fa);
        jdbc.update("insert into item.item_factory(id, item_id, factory_id, active) values (?, ?, ?, true)", UUID.randomUUID(), itemId, fb);

        mgrA = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fa);
        mgrB = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fb);
        viewerA = TestUsers.create(jdbc, "VIEWER", "FACTORY", fa);

        UUID roleId = UUID.randomUUID();
        jdbc.update("insert into iam.role(id, code, name, system_role) values (?, ?, 'Planner Only', false)", roleId, "PLNONLY_" + tag);
        jdbc.update("""
                insert into iam.role_permission(role_id, permission_code)
                select ?, p.code from (values ('PLAN_VIEW'), ('PLAN_MANAGE')) as p(code)""", roleId);
        plannerNoWoManage = TestUsers.create(jdbc, "PLNONLY_" + tag, "FACTORY", fa);
    }

    @Test
    void enforcesFactoryScopeAndSeparateWoManageAuthorityOnGeneration() throws Exception {
        LocalDate from = LocalDate.of(2026, 12, 14);
        LocalDate to = from.plusDays(6);

        String bodyA = """
                {"factoryId":"%s","name":"Plan A","periodFrom":"%s","periodTo":"%s",
                 "lines":[{"itemId":"%s","plannedQty":5,"uom":"PCS","dueDate":"%s"}]}"""
                .formatted(fa, from, to, itemId, from.plusDays(2));

        String created = mvc.perform(post("/api/v1/production-plans")
                        .header("Authorization", plannerNoWoManage.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bodyA))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID planA = UUID.fromString(new ObjectMapper().readTree(created).get("id").asText());

        mvc.perform(post("/api/v1/production-plans/{id}/confirm", planA).header("Authorization", plannerNoWoManage.bearer()))
                .andExpect(status().isOk());

        // Viewer in fa can view plan & schedule, cannot create or reschedule
        mvc.perform(get("/api/v1/production-plans/{id}", planA).header("Authorization", viewerA.bearer()))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/production-plans").header("Authorization", viewerA.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content(bodyA))
                .andExpect(status().isForbidden());

        // Planner without WO_MANAGE cannot generate WOs (403)
        mvc.perform(post("/api/v1/production-plans/{id}/generate-work-orders", planA)
                        .header("Authorization", plannerNoWoManage.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());

        // Factory B manager gets 404 on Factory A plan & schedule
        mvc.perform(get("/api/v1/production-plans/{id}", planA).header("Authorization", mgrB.bearer()))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/planning/schedule").param("factoryId", fa.toString()).header("Authorization", mgrB.bearer()))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/production-plans").header("Authorization", mgrB.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }
}
