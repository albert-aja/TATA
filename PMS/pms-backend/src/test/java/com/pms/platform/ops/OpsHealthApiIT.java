package com.pms.platform.ops;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

@AutoConfigureMockMvc
@Import(TestDecoderConfig.class)
class OpsHealthApiIT extends PostgresIT {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    User superAdmin, factoryManager, viewer;

    @BeforeEach
    void fixture() {
        String tag = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID org = UUID.randomUUID(), le = UUID.randomUUID(), fa = UUID.randomUUID();
        jdbc.update("insert into org.organization(id, code, name) values (?, ?, 'O')", org, "OOPS" + tag);
        jdbc.update("insert into org.legal_entity(id, organization_id, code, name) values (?, ?, ?, 'LE')", le, org, "LOPS" + tag);
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'FA')", fa, org, le, "FOPS" + tag);

        superAdmin = TestUsers.create(jdbc, "SUPER_ADMIN", "ORG", null);
        factoryManager = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fa);
        viewer = TestUsers.create(jdbc, "VIEWER", "ORG", null);
    }

    @Test
    void exposesProbesSecurityHeadersCorrelationIdAndOrgWideHealthSummary() throws Exception {
        mvc.perform(get("/actuator/health/liveness").header("X-Correlation-Id", "probe-123"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Correlation-Id", "probe-123"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(jsonPath("$.status").value("UP"));

        mvc.perform(get("/actuator/health/readiness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));

        mvc.perform(get("/api/v1/ops/health-summary").header("Authorization", factoryManager.bearer()))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/ops/health-summary").header("Authorization", viewer.bearer()))
                .andExpect(status().isForbidden());

        mvc.perform(get("/api/v1/ops/health-summary").header("Authorization", superAdmin.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.overallStatus").value("HEALTHY"))
                .andExpect(jsonPath("$.databaseUp").value(true))
                .andExpect(jsonPath("$.storageWritable").value(true));
    }
}
