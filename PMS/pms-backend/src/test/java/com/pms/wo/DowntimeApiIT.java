package com.pms.wo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pms.support.PostgresIT;
import com.pms.support.TestDecoderConfig;
import com.pms.support.TestUsers;
import com.pms.support.TestUsers.User;
import java.time.Instant;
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
class DowntimeApiIT extends PostgresIT {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    private static final ObjectMapper JSON = new ObjectMapper();

    UUID fa, fb, wsA, wsB, woA, woB;
    User mgrA, mgrB, viewerA, operatorA;

    @BeforeEach
    void fixture() {
        String tag = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID org = UUID.randomUUID(), le = UUID.randomUUID();
        jdbc.update("insert into org.organization(id, code, name) values (?, ?, 'O')", org, "ODT" + tag);
        jdbc.update("insert into org.legal_entity(id, organization_id, code, name) values (?, ?, ?, 'LE')", le, org, "LDT" + tag);
        fa = UUID.randomUUID();
        fb = UUID.randomUUID();
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'FA')", fa, org, le, "FA" + tag);
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'FB')", fb, org, le, "FB" + tag);
        wsA = UUID.randomUUID();
        wsB = UUID.randomUUID();
        jdbc.update("insert into org.workstation(id, factory_id, code, name, type) values (?, ?, ?, 'Press A', 'PRESS')", wsA, fa, "PA-" + tag);
        jdbc.update("insert into org.workstation(id, factory_id, code, name, type) values (?, ?, ?, 'Press B', 'PRESS')", wsB, fb, "PB-" + tag);

        UUID uomId = UUID.randomUUID(), itemId = UUID.randomUUID();
        jdbc.update("insert into item.uom(id, code, name) values (?, ?, 'Piece') on conflict (code) do update set name = 'Piece'", uomId, "PCS");
        UUID pcsId = jdbc.queryForObject("select id from item.uom where code = 'PCS'", UUID.class);
        jdbc.update("insert into item.item(id, code, name, kind, base_uom_id) values (?, ?, 'Widget', 'FINISHED_GOOD', ?)", itemId, "FG-" + tag, pcsId);

        woA = UUID.randomUUID();
        woB = UUID.randomUUID();
        jdbc.update("insert into wo.work_order(id, doc_no, factory_id, item_id, uom, planned_qty, status) values (?, ?, ?, ?, 'PCS', 10, 'IN_PROGRESS')",
                woA, "WO-A-" + tag, fa, itemId);
        jdbc.update("insert into wo.work_order(id, doc_no, factory_id, item_id, uom, planned_qty, status) values (?, ?, ?, ?, 'PCS', 10, 'IN_PROGRESS')",
                woB, "WO-B-" + tag, fb, itemId);

        mgrA = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fa);
        mgrB = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fb);
        viewerA = TestUsers.create(jdbc, "VIEWER", "FACTORY", fa);

        // Custom operator role with DOWNTIME_VIEW + DOWNTIME_RECORD only (no DOWNTIME_MANAGE)
        UUID opRoleId = UUID.randomUUID();
        jdbc.update("insert into iam.role(id, code, name) values (?, ?, 'Operator')", opRoleId, "OP_" + tag);
        jdbc.update("insert into iam.role_permission(role_id, permission_code) values (?, 'DOWNTIME_VIEW'), (?, 'DOWNTIME_RECORD')", opRoleId, opRoleId);
        operatorA = TestUsers.create(jdbc, "OP_" + tag, "FACTORY", fa);
    }

    @Test
    void managedCategoriesAndStartStopIdempotencyAndScopeMatrix() throws Exception {
        // Seeded categories visible to viewer and operator
        mvc.perform(get("/api/v1/downtime-categories").header("Authorization", viewerA.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].code", hasItem("MECH")));

        // Operator cannot manage categories -> 403; Factory Manager can
        String newCat = """
                {"code":"TOOL","name":"Tool calibration","planned":true}""";
        mvc.perform(post("/api/v1/downtime-categories").header("Authorization", operatorA.bearer()).contentType(MediaType.APPLICATION_JSON).content(newCat))
                .andExpect(status().isForbidden());
        MvcResult catRes = mvc.perform(post("/api/v1/downtime-categories").header("Authorization", mgrA.bearer()).contentType(MediaType.APPLICATION_JSON).content(newCat))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("TOOL"))
                .andReturn();
        String catId = JSON.readTree(catRes.getResponse().getContentAsString()).get("id").asText();

        mvc.perform(put("/api/v1/downtime-categories/" + catId).header("Authorization", mgrA.bearer())
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Tooling calibration\",\"planned\":true,\"active\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Tooling calibration"));

        Instant started = Instant.parse("2026-12-12T08:00:00Z");
        Instant ended = Instant.parse("2026-12-12T08:25:00Z");

        String startBody = """
                {"workstationId":"%s","categoryCode":"TOOL","woId":"%s","reason":"Die jam","startedAt":"%s"}"""
                .formatted(wsA, woA, started);

        // Missing Idempotency-Key -> 400
        mvc.perform(post("/api/v1/downtime-events/start").header("Authorization", operatorA.bearer())
                .contentType(MediaType.APPLICATION_JSON).content(startBody))
                .andExpect(status().isBadRequest());

        // Viewer -> 403; mgrB -> 404
        UUID startKey = UUID.randomUUID();
        mvc.perform(post("/api/v1/downtime-events/start").header("Authorization", viewerA.bearer())
                .header("Idempotency-Key", startKey).contentType(MediaType.APPLICATION_JSON).content(startBody))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/downtime-events/start").header("Authorization", mgrB.bearer())
                .header("Idempotency-Key", startKey).contentType(MediaType.APPLICATION_JSON).content(startBody))
                .andExpect(status().isNotFound());

        // Cross-factory WO link rejected with 422
        String badWoBody = """
                {"workstationId":"%s","categoryCode":"MECH","woId":"%s"}""".formatted(wsA, woB);
        mvc.perform(post("/api/v1/downtime-events/start").header("Authorization", operatorA.bearer())
                .header("Idempotency-Key", UUID.randomUUID()).contentType(MediaType.APPLICATION_JSON).content(badWoBody))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("DOWNTIME_WO_FACTORY_MISMATCH"));

        // Operator starts downtime
        MvcResult startRes = mvc.perform(post("/api/v1/downtime-events/start").header("Authorization", operatorA.bearer())
                .header("Idempotency-Key", startKey).contentType(MediaType.APPLICATION_JSON).content(startBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.categoryCode").value("TOOL"))
                .andExpect(jsonPath("$.planned").value(true))
                .andExpect(jsonPath("$.woId").value(woA.toString()))
                .andExpect(jsonPath("$.recordedBy").value(operatorA.profileId().toString()))
                .andExpect(jsonPath("$.duplicate").value(false))
                .andReturn();
        String eventId = JSON.readTree(startRes.getResponse().getContentAsString()).get("id").asText();

        // Retry with same Idempotency-Key replays cleanly
        mvc.perform(post("/api/v1/downtime-events/start").header("Authorization", operatorA.bearer())
                .header("Idempotency-Key", startKey).contentType(MediaType.APPLICATION_JSON).content(startBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(eventId))
                .andExpect(jsonPath("$.duplicate").value(true));

        // Second start with NEW key while open -> 409 WORKSTATION_ALREADY_DOWN
        mvc.perform(post("/api/v1/downtime-events/start").header("Authorization", operatorA.bearer())
                .header("Idempotency-Key", UUID.randomUUID()).contentType(MediaType.APPLICATION_JSON).content(startBody))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("WORKSTATION_ALREADY_DOWN"));

        // Stop with invalid earlier timestamp -> 422
        mvc.perform(post("/api/v1/downtime-events/" + eventId + "/stop").header("Authorization", operatorA.bearer())
                .header("Idempotency-Key", UUID.randomUUID()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"endedAt\":\"2026-12-12T07:50:00Z\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INVALID_DOWNTIME_END"));

        // Stop with Idempotency-Key (durationSeconds = 1500)
        UUID stopKey = UUID.randomUUID();
        String stopBody = "{\"endedAt\":\"" + ended + "\",\"reason\":\"Replaced pin\"}";
        mvc.perform(post("/api/v1/downtime-events/" + eventId + "/stop").header("Authorization", operatorA.bearer())
                .header("Idempotency-Key", stopKey).contentType(MediaType.APPLICATION_JSON).content(stopBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.durationSeconds").value(1500))
                .andExpect(jsonPath("$.stoppedBy").value(operatorA.profileId().toString()))
                .andExpect(jsonPath("$.duplicate").value(false));

        // Replay stop -> duplicate=true; new stop key -> 409 DOWNTIME_ALREADY_STOPPED
        mvc.perform(post("/api/v1/downtime-events/" + eventId + "/stop").header("Authorization", operatorA.bearer())
                .header("Idempotency-Key", stopKey).contentType(MediaType.APPLICATION_JSON).content(stopBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.duplicate").value(true));
        mvc.perform(post("/api/v1/downtime-events/" + eventId + "/stop").header("Authorization", operatorA.bearer())
                .header("Idempotency-Key", UUID.randomUUID()).contentType(MediaType.APPLICATION_JSON).content(stopBody))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DOWNTIME_ALREADY_STOPPED"));

        // Paginated list scoped to factory
        mvc.perform(get("/api/v1/downtime-events").param("page", "0").param("size", "20").header("Authorization", viewerA.bearer()))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Total-Count", "1"))
                .andExpect(jsonPath("$", hasSize(1)));
        mvc.perform(get("/api/v1/downtime-events").header("Authorization", mgrB.bearer()))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Total-Count", "0"))
                .andExpect(jsonPath("$", hasSize(0)));

        assertThat(jdbc.queryForObject("select count(*) from audit.audit_log where action = 'DOWNTIME_STOPPED' and factory_id = ?", Integer.class, fa))
                .isEqualTo(1);
    }
}
