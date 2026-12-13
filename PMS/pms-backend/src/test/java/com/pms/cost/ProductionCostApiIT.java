package com.pms.cost;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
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
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@AutoConfigureMockMvc
@Import(TestDecoderConfig.class)
class ProductionCostApiIT extends PostgresIT {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    private static final ObjectMapper JSON = new ObjectMapper();

    UUID fa, wsId, rmId, fgId, woId;
    User admin, approver, costViewer;

    @BeforeEach
    void fixture() {
        String tag = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID org = UUID.randomUUID(), le = UUID.randomUUID();
        jdbc.update("insert into org.organization(id, code, name) values (?, ?, 'O')", org, "OPC" + tag);
        jdbc.update("insert into org.legal_entity(id, organization_id, code, name) values (?, ?, ?, 'LE')", le, org, "LPC" + tag);
        fa = UUID.randomUUID();
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'FA')", fa, org, le, "FPC" + tag);
        wsId = UUID.randomUUID();
        jdbc.update("insert into org.workstation(id, factory_id, code, name, type) values (?, ?, ?, 'Line 1', 'ASSEMBLY')",
                wsId, fa, "WPC-" + tag);

        rmId = UUID.randomUUID();
        fgId = UUID.randomUUID();
        jdbc.update("insert into item.item(id, code, name, kind, base_uom, is_purchased) values (?, ?, 'Raw Plate', 'RAW_MATERIAL', 'KG', true)",
                rmId, "RMPC-" + tag);
        jdbc.update("insert into item.item(id, code, name, kind, base_uom, is_serial_tracked, is_manufactured, cost_granularity) values (?, ?, 'Unit Assembly', 'FINISHED_GOOD', 'PCS', true, true, 'UNIT')",
                fgId, "FGPC-" + tag);

        woId = UUID.randomUUID();
        jdbc.update("""
                insert into wo.work_order(id, no, factory_id, item_id, item_code, item_name, planned_qty, uom, planned_base_qty, status, completed_base_qty, actual_start, actual_end)
                values (?, ?, ?, ?, ?, 'Unit Assembly', 2, 'PCS', 2, 'COMPLETED', 2, now() - interval '2 hours', now())""",
                woId, "WO-PC-" + tag, fa, fgId, "FGPC-" + tag);
        jdbc.update("""
                insert into wo.wo_operation(id, wo_id, seq, name, workstation_type, workstation_id, status, planned_minutes, actual_minutes)
                values (?, ?, 10, 'Assemble', 'ASSEMBLY', ?, 'DONE', 60, 60)""",
                UUID.randomUUID(), woId, wsId);
        UUID reqId = UUID.randomUUID();
        jdbc.update("""
                insert into wo.wo_material_requirement(id, wo_id, line_no, component_item_id, component_code, component_name, required_qty, uom, issue_method, issued_qty, consumed_qty, returned_qty, scrapped_qty)
                values (?, ?, 1, ?, ?, 'Raw Plate', 4, 'KG', 'MANUAL', 4, 4, 0, 0)""",
                reqId, woId, rmId, "RMPC-" + tag);
        jdbc.update("""
                insert into wo.wo_movement(id, wo_id, kind, batch_id, line_idx, doc_no, requirement_id, item_id, item_code, qty, uom, qty_base)
                values (?, ?, 'CONSUME', ?, 1, ?, ?, ?, ?, 4, 'KG', 4)""",
                UUID.randomUUID(), woId, UUID.randomUUID(), "WO-PC-" + tag, reqId, rmId, "RMPC-" + tag);
        jdbc.update("""
                insert into wo.wo_movement(id, wo_id, kind, batch_id, line_idx, doc_no, item_id, item_code, lot_no, qty, uom, qty_base, serials)
                values (?, ?, 'OUTPUT', ?, 2, ?, ?, ?, ?, 2, 'PCS', 2, array['SN-001','SN-002'])""",
                UUID.randomUUID(), woId, UUID.randomUUID(), "WO-PC-" + tag, fgId, "FGPC-" + tag, "LOT-" + tag);

        admin = TestUsers.create(jdbc, "SUPER_ADMIN", "ORG", null);
        approver = TestUsers.create(jdbc, "SUPER_ADMIN", "FACTORY", fa);

        UUID viewRole = UUID.randomUUID();
        jdbc.update("insert into iam.role(id, code, name, system_role) values (?, ?, 'Cost Viewer Only', false)", viewRole, "CV_" + tag);
        jdbc.update("insert into iam.role_permission(role_id, permission_code) values (?, 'COST_VIEW')", viewRole);
        costViewer = TestUsers.create(jdbc, "CV_" + tag, "FACTORY", fa);
    }

    @Test
    void provisionalWaiveFinalizeAdjustAndVarianceEndToEnd() throws Exception {
        String today = LocalDate.now().toString();

        // Setup approved LABOR rate only (no MACHINE rate -> MACHINE_POSTED will stay PENDING!)
        MvcResult rateRes = mvc.perform(post("/api/v1/cost/rates")
                        .header("Authorization", admin.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"factoryId":"%s","rateType":"LABOR","workstationId":"%s","ratePerHour":50000,"currency":"IDR","effectiveFrom":"%s"}"""
                                .formatted(fa, wsId, today)))
                .andExpect(status().isCreated()).andReturn();
        UUID rateId = UUID.fromString(JSON.readTree(rateRes.getResponse().getContentAsString()).get("id").asText());
        mvc.perform(post("/api/v1/cost/rates/{id}/submit", rateId).header("Authorization", admin.bearer())).andExpect(status().isOk());
        mvc.perform(post("/api/v1/cost/rates/{id}/approve", rateId).header("Authorization", approver.bearer())).andExpect(status().isOk());

        // Setup approved standard revision for fgId (Material 2kg @ 10000 = 20000, Labor 0.5h @ 50000 = 25000 -> total 45000)
        MvcResult stdRes = mvc.perform(post("/api/v1/cost/standards")
                        .header("Authorization", admin.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "factoryId":"%s","itemId":"%s","effectiveFrom":"%s",
                                  "elements":[
                                    {"costElement":"MATERIAL","componentItemId":"%s","qtyPerBase":2,"unitPriceOrRate":10000,"priceSource":"MANUAL"},
                                    {"costElement":"LABOR","costRateId":"%s","qtyPerBase":0.5,"unitPriceOrRate":50000,"priceSource":"RATE"}
                                  ]
                                }""".formatted(fa, fgId, today, rmId, rateId)))
                .andExpect(status().isCreated()).andReturn();
        UUID stdRevId = UUID.fromString(JSON.readTree(stdRes.getResponse().getContentAsString()).get("revisionId").asText());
        mvc.perform(post("/api/v1/cost/standards/{id}/submit", stdRevId).header("Authorization", admin.bearer())).andExpect(status().isOk());
        mvc.perform(post("/api/v1/cost/standards/{id}/approve", stdRevId).header("Authorization", approver.bearer())).andExpect(status().isOk());

        // 1. Compute PROVISIONAL cost: 4 kg RM @ 12000 = 48000 + 1 hr LABOR @ 50000 = 50000 -> 98000 total (49000 / UNIT)
        MvcResult compRes = mvc.perform(post("/api/v1/cost/production/compute")
                        .header("Authorization", admin.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"woId":"%s","materialUnitPrices":{"%s":12000}}""".formatted(woId, rmId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PROVISIONAL"))
                .andExpect(jsonPath("$.scope").value("UNIT"))
                .andExpect(jsonPath("$.totalAmount").value(98000))
                .andExpect(jsonPath("$.units.length()").value(2))
                .andReturn();
        UUID prodId = UUID.fromString(JSON.readTree(compRes.getResponse().getContentAsString()).get("id").asText());

        // 2. Finalize blocked while MACHINE_POSTED is PENDING
        mvc.perform(post("/api/v1/cost/production/{id}/finalize", prodId).header("Authorization", admin.bearer()))
                .andExpect(status().isUnprocessableEntity());

        // 3. Waive MACHINE_POSTED (COST_OVERRIDE), then finalize
        mvc.perform(post("/api/v1/cost/production/{id}/waive", prodId)
                        .header("Authorization", admin.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"component":"MACHINE_POSTED","reason":"Manual assembly cell"}"""))
                .andExpect(status().isOk());

        mvc.perform(post("/api/v1/cost/production/{id}/finalize", prodId).header("Authorization", admin.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FINAL"))
                .andExpect(jsonPath("$.variances.length()").value(2));

        // DB immutability triggers block mutating FINAL cost or cost_ledger
        assertThatThrownBy(() -> jdbc.update("update cost.production_cost set total_amount = 1 where id = ?", prodId))
                .isInstanceOf(DataAccessException.class);

        Integer finEvents = jdbc.queryForObject(
                "select count(*) from integ.outbox_event where aggregate_id = ? and event_type = 'pms.cost.production_finalized'",
                Integer.class, woId);
        assertThat(finEvents).isEqualTo(1);

        // 4. Variance endpoint requires COST_ANALYZE
        mvc.perform(get("/api/v1/cost/variances").header("Authorization", costViewer.bearer()))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/cost/variances").param("woId", woId.toString()).header("Authorization", admin.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rows.length()").value(2));

        // 5. Post-finalization adjustment (maker-checker) creates version 2 FINAL & supersedes version 1
        MvcResult adjRes = mvc.perform(post("/api/v1/cost/production/{id}/adjustments", prodId)
                        .header("Authorization", admin.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reasonCode":"INVOICE_CORR","reasonText":"Supplier surcharge","elementDeltas":{"MATERIAL":4000}}"""))
                .andExpect(status().isCreated()).andReturn();
        UUID adjId = UUID.fromString(JSON.readTree(adjRes.getResponse().getContentAsString()).get("id").asText());

        mvc.perform(post("/api/v1/cost/adjustments/{id}/submit", adjId).header("Authorization", admin.bearer()))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/cost/adjustments/{id}/approve", adjId).header("Authorization", admin.bearer()))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(post("/api/v1/cost/adjustments/{id}/approve", adjId).header("Authorization", approver.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultingCostVersion").value(2));

        mvc.perform(get("/api/v1/cost/production/{id}", prodId).header("Authorization", admin.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUPERSEDED"));

        Integer corrEvents = jdbc.queryForObject(
                "select count(*) from integ.outbox_event where aggregate_id = ? and event_type = 'pms.cost.correction_published'",
                Integer.class, woId);
        assertThat(corrEvents).isEqualTo(1);
    }
}
