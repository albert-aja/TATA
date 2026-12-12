package com.pms.org;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import org.springframework.test.web.servlet.MvcResult;

@AutoConfigureMockMvc
@Import(TestDecoderConfig.class)
class ShiftApiIT extends PostgresIT {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    private static final ObjectMapper JSON = new ObjectMapper();

    UUID fa, fb, wsA, wsB;
    User mgrA, mgrB, viewerA;

    @BeforeEach
    void fixture() {
        String tag = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID org = UUID.randomUUID(), le = UUID.randomUUID();
        jdbc.update("insert into org.organization(id, code, name) values (?, ?, 'O')", org, "OSH" + tag);
        jdbc.update("insert into org.legal_entity(id, organization_id, code, name) values (?, ?, ?, 'LE')", le, org, "LSH" + tag);
        fa = UUID.randomUUID();
        fb = UUID.randomUUID();
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'FA')", fa, org, le, "FA" + tag);
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'FB')", fb, org, le, "FB" + tag);
        wsA = UUID.randomUUID();
        wsB = UUID.randomUUID();
        jdbc.update("insert into org.workstation(id, factory_id, code, name, type) values (?, ?, ?, 'Line A', 'LINE')", wsA, fa, "WSA-" + tag);
        jdbc.update("insert into org.workstation(id, factory_id, code, name, type) values (?, ?, ?, 'Line B', 'LINE')", wsB, fb, "WSB-" + tag);
        mgrA = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fa);
        mgrB = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fb);
        viewerA = TestUsers.create(jdbc, "VIEWER", "FACTORY", fa);
    }

    @Test
    void shiftLifecycleCalendarWorkstationAssignmentAndScopeMatrix() throws Exception {
        String createBody = """
                {"factoryId":"%s","code":"DAY-1","name":"Day Shift","startTime":"06:00:00","endTime":"14:00:00","breakMinutes":30,"crossesMidnight":false}"""
                .formatted(fa);

        // Viewer in FA cannot create -> 403; Manager in FB cannot create in FA -> 404 (factory invisible)
        mvc.perform(post("/api/v1/shifts").header("Authorization", viewerA.bearer()).contentType(MediaType.APPLICATION_JSON).content(createBody))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/shifts").header("Authorization", mgrB.bearer()).contentType(MediaType.APPLICATION_JSON).content(createBody))
                .andExpect(status().isNotFound());

        // Manager in FA creates Day shift + Night shift crossing midnight
        MvcResult created = mvc.perform(post("/api/v1/shifts").header("Authorization", mgrA.bearer())
                .contentType(MediaType.APPLICATION_JSON).content(createBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("DAY-1"))
                .andExpect(jsonPath("$.breakMinutes").value(30))
                .andReturn();
        String shiftId = JSON.readTree(created.getResponse().getContentAsString()).get("id").asText();

        String nightBody = """
                {"factoryId":"%s","code":"NIGHT-1","name":"Night Shift","startTime":"22:00:00","endTime":"06:00:00","breakMinutes":30,"crossesMidnight":true}"""
                .formatted(fa);
        mvc.perform(post("/api/v1/shifts").header("Authorization", mgrA.bearer()).contentType(MediaType.APPLICATION_JSON).content(nightBody))
                .andExpect(status().isCreated());

        // Duplicate code -> 409; invalid hours -> 422 machine code
        mvc.perform(post("/api/v1/shifts").header("Authorization", mgrA.bearer()).contentType(MediaType.APPLICATION_JSON).content(createBody))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SHIFT_DUPLICATE_CODE"));

        String badHours = """
                {"factoryId":"%s","code":"BAD","name":"Bad","startTime":"14:00:00","endTime":"06:00:00","breakMinutes":0,"crossesMidnight":false}"""
                .formatted(fa);
        mvc.perform(post("/api/v1/shifts").header("Authorization", mgrA.bearer()).contentType(MediaType.APPLICATION_JSON).content(badHours))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INVALID_SHIFT_HOURS"));

        // Viewer in FA sees paginated list with X-Total-Count=2; Manager in FB sees 0
        mvc.perform(get("/api/v1/shifts").param("page", "0").param("size", "1").header("Authorization", viewerA.bearer()))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Total-Count", "2"))
                .andExpect(jsonPath("$", hasSize(1)));
        mvc.perform(get("/api/v1/shifts").header("Authorization", mgrB.bearer()))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Total-Count", "0"))
                .andExpect(jsonPath("$", hasSize(0)));

        // Shift update (with viewerA forbidden and mgrB 404)
        String updBody = """
                {"name":"Day Shift Extended","startTime":"06:00:00","endTime":"15:00:00","breakMinutes":45,"crossesMidnight":false,"active":true,"version":0}""";
        mvc.perform(put("/api/v1/shifts/" + shiftId).header("Authorization", viewerA.bearer()).contentType(MediaType.APPLICATION_JSON).content(updBody))
                .andExpect(status().isForbidden());
        mvc.perform(put("/api/v1/shifts/" + shiftId).header("Authorization", mgrB.bearer()).contentType(MediaType.APPLICATION_JSON).content(updBody))
                .andExpect(status().isNotFound());
        mvc.perform(put("/api/v1/shifts/" + shiftId).header("Authorization", mgrA.bearer()).contentType(MediaType.APPLICATION_JSON).content(updBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Day Shift Extended"))
                .andExpect(jsonPath("$.version").value(1));

        // Shift calendar upsert + cross-factory isolation
        String calBody = """
                {"factoryId":"%s","shiftDate":"2026-12-15","shiftId":"%s","isWorking":false,"note":"Holiday"}""".formatted(fa, shiftId);
        mvc.perform(put("/api/v1/shift-calendar").header("Authorization", viewerA.bearer()).contentType(MediaType.APPLICATION_JSON).content(calBody))
                .andExpect(status().isForbidden());
        mvc.perform(put("/api/v1/shift-calendar").header("Authorization", mgrA.bearer()).contentType(MediaType.APPLICATION_JSON).content(calBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.working").value(false));
        mvc.perform(get("/api/v1/shift-calendar").param("factoryId", fa.toString()).header("Authorization", viewerA.bearer()))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Total-Count", "1"))
                .andExpect(jsonPath("$[0].note").value("Holiday"));
        mvc.perform(get("/api/v1/shift-calendar").param("factoryId", fa.toString()).header("Authorization", mgrB.bearer()))
                .andExpect(status().isNotFound());

        // Workstation shift assignment + cross-factory mismatch guard
        String wsAssignMismatch = """
                {"workstationId":"%s","shiftId":"%s","effectiveFrom":"2026-12-01"}""".formatted(wsB, shiftId);
        mvc.perform(post("/api/v1/workstation-shifts").header("Authorization", mgrA.bearer()).contentType(MediaType.APPLICATION_JSON).content(wsAssignMismatch))
                .andExpect(status().isNotFound());

        String wsAssignOk = """
                {"workstationId":"%s","shiftId":"%s","effectiveFrom":"2026-12-01"}""".formatted(wsA, shiftId);
        MvcResult wsRes = mvc.perform(post("/api/v1/workstation-shifts").header("Authorization", mgrA.bearer())
                .contentType(MediaType.APPLICATION_JSON).content(wsAssignOk))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.shiftCode").value("DAY-1"))
                .andReturn();
        String assignId = JSON.readTree(wsRes.getResponse().getContentAsString()).get("id").asText();

        mvc.perform(get("/api/v1/workstation-shifts").header("Authorization", viewerA.bearer()))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Total-Count", "1"))
                .andExpect(jsonPath("$[0].workstationId").value(wsA.toString()));

        mvc.perform(get("/api/v1/workstations").header("Authorization", viewerA.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", hasItem(wsA.toString())))
                .andExpect(jsonPath("$[*].id", not(hasItem(wsB.toString()))));

        mvc.perform(post("/api/v1/workstation-shifts/" + assignId + "/deactivate").header("Authorization", mgrB.bearer()))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/workstation-shifts/" + assignId + "/deactivate").header("Authorization", mgrA.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));

        assertThat(jdbc.queryForObject("select count(*) from audit.audit_log where action = 'SHIFT_CREATED' and factory_id = ?", Integer.class, fa))
                .isEqualTo(2);
    }
}
