package com.pms.wo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.pms.inventory.InventoryClass;
import com.pms.inventory.InventoryPostingService;
import com.pms.inventory.LotSpec;
import com.pms.inventory.MovementKind;
import com.pms.inventory.PostingCommand;
import com.pms.support.PostgresIT;
import com.pms.support.TestDecoderConfig;
import com.pms.support.TestUsers;
import com.pms.support.TestUsers.User;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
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
import org.springframework.transaction.support.TransactionTemplate;

@AutoConfigureMockMvc
@Import(TestDecoderConfig.class)
class ProductionPlanApiIT extends PostgresIT {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired InventoryPostingService posting;
    @Autowired TransactionTemplate tx;

    private static final ObjectMapper JSON = new ObjectMapper();

    UUID fa, whA, binA, wsCut, fgItemId, fgNoBomId, rmItemId;
    User mgrA, viewerA;

    @BeforeEach
    void fixture() {
        String tag = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID org = UUID.randomUUID(), le = UUID.randomUUID();
        jdbc.update("insert into org.organization(id, code, name) values (?, ?, 'Org')", org, "OPP" + tag);
        jdbc.update("insert into org.legal_entity(id, organization_id, code, name) values (?, ?, ?, 'LE')", le, org, "LPP" + tag);
        fa = UUID.randomUUID();
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'Factory A')", fa, org, le, "FPP" + tag);
        whA = UUID.randomUUID();
        jdbc.update("insert into org.warehouse(id, factory_id, code, name) values (?, ?, 'WA', 'WH A')", whA, fa);
        binA = UUID.randomUUID();
        jdbc.update("insert into org.bin(id, warehouse_id, code) values (?, ?, 'B1')", binA, whA);
        wsCut = UUID.randomUUID();
        jdbc.update("insert into org.workstation(id, factory_id, code, name, type) values (?, ?, 'CUT1', 'Cutter 1', 'CUTTING')", wsCut, fa);

        // Shift + assignment so workstation has planned shift capacity
        UUID shiftId = UUID.randomUUID();
        jdbc.update("""
                insert into org.shift(id, factory_id, code, name, start_time, end_time, break_minutes, crosses_midnight, active)
                values (?, ?, 'DAY', 'Day Shift', ?, ?, 0, false, true)""",
                shiftId, fa, java.sql.Time.valueOf(LocalTime.of(8, 0)), java.sql.Time.valueOf(LocalTime.of(16, 0)));
        jdbc.update("""
                insert into org.workstation_shift(workstation_id, shift_id, effective_from, active)
                values (?, ?, ?, true)""",
                wsCut, shiftId, java.sql.Date.valueOf(LocalDate.of(2026, 1, 1)));

        fgItemId = insertItem("FG-" + tag, "FINISHED_GOOD");
        fgNoBomId = insertItem("FGNB-" + tag, "FINISHED_GOOD");
        rmItemId = insertItem("RM-" + tag, "RAW_MATERIAL");

        // Approved BOM: 2 RM per 1 FG
        UUID bom = UUID.randomUUID(), bomVer = UUID.randomUUID();
        jdbc.update("insert into bom.bom(id, item_id) values (?, ?)", bom, fgItemId);
        jdbc.update("insert into bom.bom_version(id, bom_id, version_no, base_qty, base_uom, yield_pct) values (?, ?, 1, 1, 'PCS', 100)", bomVer, bom);
        jdbc.update("insert into bom.bom_line(bom_version_id, line_no, component_item_id, qty_per_base, uom, scrap_pct) values (?, 1, ?, 2, 'PCS', 0)", bomVer, rmItemId);
        jdbc.update("update bom.bom_version set status = 'APPROVED' where id = ?", bomVer);
        jdbc.update("update bom.bom set current_version_id = ? where id = ?", bomVer, bom);

        // Approved routing assigned to wsCut: 30 min setup + 10 min/unit
        UUID rtg = UUID.randomUUID(), rtgVer = UUID.randomUUID(), rtgOp = UUID.randomUUID();
        jdbc.update("insert into rtg.routing(id, item_id) values (?, ?)", rtg, fgItemId);
        jdbc.update("insert into rtg.routing_version(id, routing_id, version_no) values (?, ?, 1)", rtgVer, rtg);
        jdbc.update("insert into rtg.routing_operation(id, routing_version_id, seq, name, workstation_type, setup_min, run_min_per_unit, qc_required) values (?, ?, 10, 'Cut', 'CUTTING', 30, 10, false)", rtgOp, rtgVer);
        jdbc.update("update rtg.routing_version set status = 'APPROVED' where id = ?", rtgVer);
        jdbc.update("update rtg.routing set current_version_id = ? where id = ?", rtgVer, rtg);
        jdbc.update("insert into rtg.operation_assignment(routing_operation_id, factory_id, workstation_id) values (?, ?, ?)", rtgOp, fa, wsCut);

        // Post 5 PCS of RM stock (so planning 10 FG needing 20 RM shows shortage of 15)
        Instant now = Instant.now();
        tx.executeWithoutResult(st -> posting.post(new PostingCommand(
                fa, whA, binA, rmItemId, InventoryClass.RAW, MovementKind.RECEIPT,
                new BigDecimal("5"), "PCS",
                new LotSpec("RM-LOT-" + tag, null, now, now.plus(90, ChronoUnit.DAYS)),
                List.of(), "GRN", UUID.randomUUID(), "1", UUID.randomUUID(), null)));

        mgrA = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fa);
        viewerA = TestUsers.create(jdbc, "VIEWER", "FACTORY", fa);
    }

    private UUID insertItem(String code, String kind) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into item.item(id, code, name, kind, base_uom, status) values (?, ?, ?, ?, 'PCS', 'ACTIVE')",
                id, code, "Item " + code, kind);
        jdbc.update("insert into item.item_factory(id, item_id, factory_id, active) values (?, ?, ?, true)",
                UUID.randomUUID(), id, fa);
        return id;
    }

    @Test
    void fullPlanToWorkOrderReadinessScheduleAndRescheduleFlow() throws Exception {
        LocalDate from = LocalDate.of(2026, 12, 14);
        LocalDate to = from.plusDays(6);

        // 1. Create DRAFT plan
        String createBody = """
                {
                  "factoryId":"%s",
                  "name":"Weekly Run",
                  "periodFrom":"%s",
                  "periodTo":"%s",
                  "lines":[
                    {"itemId":"%s","plannedQty":10,"uom":"PCS","dueDate":"%s","priority":3,"source":"MANUAL","outputWarehouseId":"%s"},
                    {"itemId":"%s","plannedQty":2,"uom":"PCS","dueDate":"%s","priority":6,"source":"DEMAND","sourceRef":"ORD-9"}
                  ]
                }""".formatted(fa, from, to, fgItemId, from.plusDays(3), whA, fgNoBomId, from.plusDays(4));

        MvcResult createRes = mvc.perform(post("/api/v1/production-plans")
                        .header("Authorization", mgrA.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.lines", hasSize(2)))
                .andReturn();
        JsonNode created = JSON.readTree(createRes.getResponse().getContentAsString());
        UUID planId = UUID.fromString(created.get("id").asText());
        UUID line1Id = UUID.fromString(created.get("lines").get(0).get("id").asText());
        long version = created.get("version").asLong();

        // 2. Check material readiness (10 FG needs 20 RM vs 5 available -> 15 short, plus fgNoBomId missing BOM)
        mvc.perform(get("/api/v1/production-plans/{id}/readiness", planId).header("Authorization", viewerA.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ready").value(false))
                .andExpect(jsonPath("$.missingBomItemCodes", hasSize(1)))
                .andExpect(jsonPath("$.components[0].grossRequiredBaseQty").value(20))
                .andExpect(jsonPath("$.components[0].availableBaseQty").value(5))
                .andExpect(jsonPath("$.components[0].shortageBaseQty").value(15));

        // 3. Edit DRAFT plan to drop missing-BOM line, then Confirm
        String updateBody = """
                {
                  "factoryId":"%s",
                  "name":"Weekly Run v2",
                  "periodFrom":"%s",
                  "periodTo":"%s",
                  "version":%d,
                  "lines":[
                    {"itemId":"%s","plannedQty":10,"uom":"PCS","dueDate":"%s","priority":3,"source":"MANUAL","outputWarehouseId":"%s"}
                  ]
                }""".formatted(fa, from, to, version, fgItemId, from.plusDays(3), whA);
        mvc.perform(put("/api/v1/production-plans/{id}", planId)
                        .header("Authorization", mgrA.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Weekly Run v2"))
                .andExpect(jsonPath("$.lines", hasSize(1)));

        mvc.perform(post("/api/v1/production-plans/{id}/confirm", planId).header("Authorization", mgrA.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFIRMED"));

        // 4. Generate WOs from confirmed plan, then release created WO so operations populate schedule load
        MvcResult genRes = mvc.perform(post("/api/v1/production-plans/{id}/generate-work-orders", planId)
                        .header("Authorization", mgrA.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.createdWorkOrders", hasSize(1)))
                .andReturn();
        UUID woId = UUID.fromString(JSON.readTree(genRes.getResponse().getContentAsString())
                .get("createdWorkOrders").get(0).get("id").asText());

        // Repeat generate returns 0 new WOs when line already covered
        mvc.perform(post("/api/v1/production-plans/{id}/generate-work-orders", planId)
                        .header("Authorization", mgrA.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.createdWorkOrders", hasSize(0)));

        // Cancel refusal while non-cancelled WO exists
        mvc.perform(post("/api/v1/production-plans/{id}/cancel", planId)
                        .header("Authorization", mgrA.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Abort\"}"))
                .andExpect(status().isConflict());

        // Release WO so Cut operation (30 + 10*10 = 130 min) hits workstation load
        mvc.perform(post("/api/v1/work-orders/{id}/release", woId).param("reserve", "false")
                        .header("Authorization", mgrA.bearer()))
                .andExpect(status().isOk());

        MvcResult schedRes = mvc.perform(get("/api/v1/planning/schedule")
                        .param("factoryId", fa.toString())
                        .param("from", from.toString())
                        .param("to", to.toString())
                        .header("Authorization", viewerA.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.workOrders", hasSize(1)))
                .andExpect(jsonPath("$.workOrders[0].totalPlannedMinutes").value(130))
                .andExpect(jsonPath("$.workstationLoads[0].scheduledMinutes").value(130))
                .andExpect(jsonPath("$.workstationLoads[0].availableShiftMinutes").value(3360))
                .andReturn();
        long woVersion = JSON.readTree(schedRes.getResponse().getContentAsString())
                .get("workOrders").get(0).get("version").asLong();

        // 5. Reschedule WO
        mvc.perform(post("/api/v1/planning/work-orders/{id}/reschedule", woId)
                        .header("Authorization", mgrA.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"plannedStart":"%s","plannedEnd":"%s","priority":2,"version":%d}"""
                                .formatted(from.plusDays(1), from.plusDays(5), woVersion)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.priority").value(2))
                .andExpect(jsonPath("$.plannedStart").value(from.plusDays(1).toString()));

        // 6. Close plan
        mvc.perform(post("/api/v1/production-plans/{id}/close", planId).header("Authorization", mgrA.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CLOSED"));

        assertThat(line1Id).isNotNull();
    }
}
