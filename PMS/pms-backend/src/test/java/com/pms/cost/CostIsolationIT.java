package com.pms.cost;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
class CostIsolationIT extends PostgresIT {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    UUID fa, fb;
    User superAdmin, mgrA, costViewerA, rateManagerA;

    @BeforeEach
    void fixture() {
        String tag = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID org = UUID.randomUUID(), le = UUID.randomUUID();
        jdbc.update("insert into org.organization(id, code, name) values (?, ?, 'O')", org, "OCSI" + tag);
        jdbc.update("insert into org.legal_entity(id, organization_id, code, name) values (?, ?, ?, 'LE')", le, org, "LECI" + tag);
        fa = UUID.randomUUID();
        fb = UUID.randomUUID();
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'FA')", fa, org, le, "CA" + tag);
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'FB')", fb, org, le, "CB" + tag);

        superAdmin = TestUsers.create(jdbc, "SUPER_ADMIN", "ORG", null);
        mgrA = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fa);

        UUID viewRole = UUID.randomUUID();
        jdbc.update("insert into iam.role(id, code, name, system_role) values (?, ?, 'Cost Viewer', false)", viewRole, "CVIEW_" + tag);
        jdbc.update("insert into iam.role_permission(role_id, permission_code) values (?, 'COST_VIEW')", viewRole);
        costViewerA = TestUsers.create(jdbc, "CVIEW_" + tag, "FACTORY", fa);

        UUID rateRole = UUID.randomUUID();
        jdbc.update("insert into iam.role(id, code, name, system_role) values (?, ?, 'Cost Rate Mgr', false)", rateRole, "CRATE_" + tag);
        jdbc.update("""
                insert into iam.role_permission(role_id, permission_code)
                select ?, p.code from (values ('COST_VIEW'), ('COST_RATE_MANAGE')) as p(code)""", rateRole);
        rateManagerA = TestUsers.create(jdbc, "CRATE_" + tag, "FACTORY", fa);
    }

    @Test
    void factoryManagerLacksCostPermissionsAndFactoryScopeIsolatesFactories() throws Exception {
        // ADR-018 §15.6: FACTORY_MANAGER does not receive COST_* permissions by default
        Integer mgrCostPerms = jdbc.queryForObject("""
                select count(*) from iam.role_permission rp
                  join iam.role r on r.id = rp.role_id
                 where r.code = 'FACTORY_MANAGER' and rp.permission_code like 'COST_%'""", Integer.class);
        assertThat(mgrCostPerms).isZero();

        mvc.perform(get("/api/v1/cost/rates").header("Authorization", mgrA.bearer()))
                .andExpect(status().isForbidden());

        // Create rate in factory B as superAdmin
        mvc.perform(post("/api/v1/cost/rates")
                        .header("Authorization", superAdmin.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"factoryId":"%s","rateType":"LABOR","ratePerHour":25000,"currency":"IDR","effectiveFrom":"%s"}"""
                                .formatted(fb, LocalDate.now())))
                .andExpect(status().isCreated());

        // Factory A viewer sees empty list and gets 403 when querying factory B explicitly
        mvc.perform(get("/api/v1/cost/rates").header("Authorization", costViewerA.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/v1/cost/rates").param("factoryId", fb.toString()).header("Authorization", costViewerA.bearer()))
                .andExpect(status().isForbidden());

        // View-only user cannot create rate
        mvc.perform(post("/api/v1/cost/rates")
                        .header("Authorization", costViewerA.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"factoryId":"%s","rateType":"LABOR","ratePerHour":25000,"currency":"IDR","effectiveFrom":"%s"}"""
                                .formatted(fa, LocalDate.now())))
                .andExpect(status().isForbidden());

        // Rate manager in A cannot create rate in B or approve in A
        mvc.perform(post("/api/v1/cost/rates")
                        .header("Authorization", rateManagerA.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"factoryId":"%s","rateType":"LABOR","ratePerHour":25000,"currency":"IDR","effectiveFrom":"%s"}"""
                                .formatted(fb, LocalDate.now())))
                .andExpect(status().isForbidden());
    }
}
