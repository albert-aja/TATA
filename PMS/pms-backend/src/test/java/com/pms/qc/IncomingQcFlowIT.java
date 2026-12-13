package com.pms.qc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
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
class IncomingQcFlowIT extends PostgresIT {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    private static final ObjectMapper JSON = new ObjectMapper();

    UUID fa, whA, binA, supplierId, rmItemId, fgItemId, woId;
    User admin, mgrA, viewerA;

    @BeforeEach
    void fixture() {
        String tag = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID org = UUID.randomUUID(), le = UUID.randomUUID();
        jdbc.update("insert into org.organization(id, code, name) values (?, ?, 'O')", org, "OIQ" + tag);
        jdbc.update("insert into org.legal_entity(id, organization_id, code, name) values (?, ?, ?, 'LE')", le, org, "LIQ" + tag);
        fa = UUID.randomUUID();
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'FA')", fa, org, le, "FIQ" + tag);
        whA = UUID.randomUUID();
        jdbc.update("insert into org.warehouse(id, factory_id, code, name) values (?, ?, 'W1', 'W1')", whA, fa);
        binA = UUID.randomUUID();
        jdbc.update("insert into org.bin(id, warehouse_id, code) values (?, ?, 'B1')", binA, whA);

        supplierId = UUID.randomUUID();
        jdbc.update("insert into proc.supplier(id, code, name, active) values (?, ?, 'Steel Co', true)", supplierId, "SUP-" + tag);

        rmItemId = UUID.randomUUID();
        jdbc.update("insert into item.item(id, code, name, kind, base_uom, is_lot_tracked) values (?, ?, 'Raw Steel', 'RAW_MATERIAL', 'PCS', true)",
                rmItemId, "RM-" + tag);
        jdbc.update("insert into item.item_factory(id, item_id, factory_id, active) values (?, ?, ?, true)", UUID.randomUUID(), rmItemId, fa);

        fgItemId = UUID.randomUUID();
        jdbc.update("insert into item.item(id, code, name, kind, base_uom, is_lot_tracked) values (?, ?, 'Widget', 'FINISHED_GOOD', 'PCS', true)",
                fgItemId, "FG-" + tag);
        jdbc.update("insert into item.item_factory(id, item_id, factory_id, active) values (?, ?, ?, true)", UUID.randomUUID(), fgItemId, fa);

        // Approved BOM + Released Work Order needing Raw Steel
        UUID bomId = UUID.randomUUID(), bomVerId = UUID.randomUUID();
        jdbc.update("insert into bom.bom(id, item_id) values (?, ?)", bomId, fgItemId);
        jdbc.update("insert into bom.bom_version(id, bom_id, version_no, base_qty, base_uom, yield_pct, status) values (?, ?, 1, 1, 'PCS', 100, 'APPROVED')",
                bomVerId, bomId);
        jdbc.update("update bom.bom set current_version_id = ? where id = ?", bomVerId, bomId);
        jdbc.update("insert into bom.bom_line(id, bom_version_id, line_no, component_item_id, qty_per_base, uom, scrap_pct, issue_method) values (?, ?, 1, ?, 1, 'PCS', 0, 'MANUAL')",
                UUID.randomUUID(), bomVerId, rmItemId);

        woId = UUID.randomUUID();
        jdbc.update("""
                insert into wo.work_order(id, no, factory_id, item_id, item_code, item_name, planned_qty, uom, planned_base_qty, status, output_warehouse_id, bom_version_id)
                values (?, ?, ?, ?, 'FG', 'Widget', 5, 'PCS', 5, 'RELEASED', ?, ?)""",
                woId, "WO-QC-" + tag, fa, fgItemId, whA, bomVerId);
        jdbc.update("""
                insert into wo.wo_material_requirement(id, wo_id, line_no, component_item_id, component_code, component_name, required_qty, uom, issue_method)
                values (?, ?, 1, ?, 'RM', 'Raw Steel', 5, 'PCS', 'MANUAL')""",
                UUID.randomUUID(), woId, rmItemId);

        admin = TestUsers.create(jdbc, "SUPER_ADMIN", "ORG", null);
        mgrA = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fa);
        viewerA = TestUsers.create(jdbc, "VIEWER", "FACTORY", fa);
    }

    @Test
    void incomingReceiptQuarantinesLotUntilQcPassAndBlocksOrReleasesWoIssue() throws Exception {
        // 1. Activate an INCOMING QC plan for rmItemId
        MvcResult planRes = mvc.perform(post("/api/v1/qc/plans")
                        .header("Authorization", admin.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "code": "IN-%s",
                                  "name": "Incoming Steel Check",
                                  "appliesTo": "INCOMING",
                                  "itemId": "%s",
                                  "checklistItems": [
                                    {"seq": 1, "description": "Cert verified", "checkType": "PASS_FAIL", "critical": true, "required": true}
                                  ]
                                }""".formatted(UUID.randomUUID().toString().substring(0, 6).toUpperCase(), rmItemId)))
                .andExpect(status().isCreated())
                .andReturn();
        String planId = JSON.readTree(planRes.getResponse().getContentAsString()).get("id").asText();
        mvc.perform(post("/api/v1/qc/plans/{id}/activate", planId).header("Authorization", admin.bearer()))
                .andExpect(status().isOk());

        // 2. Post Goods Receipt for 2 lots: LOT-PASS and LOT-FAIL
        MvcResult grnRes = mvc.perform(post("/api/v1/goods-receipts")
                        .header("Authorization", mgrA.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "warehouseId": "%s",
                                  "supplierId": "%s",
                                  "lines": [
                                    {"itemId": "%s", "binId": "%s", "qty": 5, "uom": "PCS", "lotNo": "LOT-QC-PASS"},
                                    {"itemId": "%s", "binId": "%s", "qty": 3, "uom": "PCS", "lotNo": "LOT-QC-FAIL"}
                                  ]
                                }""".formatted(whA, supplierId, rmItemId, binA, rmItemId, binA)))
                .andExpect(status().isCreated())
                .andReturn();
        String grnId = JSON.readTree(grnRes.getResponse().getContentAsString()).get("id").asText();

        MvcResult postRes = mvc.perform(post("/api/v1/goods-receipts/{id}/post", grnId)
                        .header("Authorization", mgrA.bearer())
                        .header("Idempotency-Key", UUID.randomUUID().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lines[0].qcStatus").value("PENDING"))
                .andExpect(jsonPath("$.lines[1].qcStatus").value("PENDING"))
                .andReturn();
        JsonNode postJson = JSON.readTree(postRes.getResponse().getContentAsString());
        String lotPassId = postJson.get("lines").get(0).get("lotId").asText();
        String lotFailId = postJson.get("lines").get(1).get("lotId").asText();

        assertThat(jdbc.queryForObject("select status from inv.lot where id = ?", String.class, UUID.fromString(lotPassId)))
                .isEqualTo("QUARANTINE");

        // 3. Attempting to issue LOT-QC-PASS to Work Order must fail with LOT_QUARANTINED
        String reqId = jdbc.queryForObject("select id::text from wo.wo_material_requirement where wo_id = ?", String.class, woId);
        mvc.perform(post("/api/v1/work-orders/{id}/issue", woId)
                        .header("Authorization", mgrA.bearer())
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"lines":[{"requirementId":"%s","warehouseId":"%s","binId":"%s","lotId":"%s","qty":2,"uom":"PCS"}]}"""
                                .formatted(reqId, whA, binA, lotPassId)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("LOT_QUARANTINED"));

        // 4. Find auto-opened inspection for LOT-QC-PASS, pass checklist & complete PASSED
        MvcResult inspListPass = mvc.perform(get("/api/v1/qc/inspections")
                        .param("lotId", lotPassId)
                        .header("Authorization", viewerA.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andReturn();
        String inspPassId = JSON.readTree(inspListPass.getResponse().getContentAsString()).get(0).get("id").asText();
        MvcResult inspPassDetail = mvc.perform(get("/api/v1/qc/inspections/{id}", inspPassId)
                        .header("Authorization", viewerA.bearer()))
                .andExpect(status().isOk())
                .andReturn();
        String check1 = JSON.readTree(inspPassDetail.getResponse().getContentAsString())
                .get("checklist").get(0).get("checklistItemId").asText();

        mvc.perform(put("/api/v1/qc/inspections/{id}/results", inspPassId)
                        .header("Authorization", mgrA.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"results":[{"checklistItemId":"%s","result":"PASS"}]}""".formatted(check1)))
                .andExpect(status().isOk());

        mvc.perform(post("/api/v1/qc/inspections/{id}/complete", inspPassId)
                        .header("Authorization", mgrA.bearer())
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"outcome\":\"PASSED\",\"decisionNote\":\"Mill cert valid\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lotStatus").value("AVAILABLE"));

        // Receipt line qcStatus updated to PASSED & WO issue now succeeds!
        mvc.perform(get("/api/v1/goods-receipts/{id}", grnId).header("Authorization", viewerA.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lines[0].qcStatus").value("PASSED"));

        mvc.perform(post("/api/v1/work-orders/{id}/issue", woId)
                        .header("Authorization", mgrA.bearer())
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"lines":[{"requirementId":"%s","warehouseId":"%s","binId":"%s","lotId":"%s","qty":2,"uom":"PCS"}]}"""
                                .formatted(reqId, whA, binA, lotPassId)))
                .andExpect(status().isOk());

        // 5. Fail inspection for LOT-QC-FAIL -> lot becomes REJECTED, receipt line FAILED, QC_FAILED notification emitted
        MvcResult inspListFail = mvc.perform(get("/api/v1/qc/inspections")
                        .param("lotId", lotFailId)
                        .header("Authorization", viewerA.bearer()))
                .andExpect(status().isOk())
                .andReturn();
        String inspFailId = JSON.readTree(inspListFail.getResponse().getContentAsString()).get(0).get("id").asText();
        MvcResult inspFailDetail = mvc.perform(get("/api/v1/qc/inspections/{id}", inspFailId)
                        .header("Authorization", viewerA.bearer()))
                .andReturn();
        String failCheck = JSON.readTree(inspFailDetail.getResponse().getContentAsString())
                .get("checklist").get(0).get("checklistItemId").asText();

        mvc.perform(put("/api/v1/qc/inspections/{id}/results", inspFailId)
                        .header("Authorization", mgrA.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"results":[{"checklistItemId":"%s","result":"FAIL"}]}""".formatted(failCheck)))
                .andExpect(status().isOk());

        mvc.perform(post("/api/v1/qc/inspections/{id}/complete", inspFailId)
                        .header("Authorization", mgrA.bearer())
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"outcome\":\"FAILED\",\"decisionNote\":\"Cracked billet\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lotStatus").value("REJECTED"));

        mvc.perform(get("/api/v1/goods-receipts/{id}", grnId).header("Authorization", viewerA.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lines[1].qcStatus").value("FAILED"));

        mvc.perform(get("/api/v1/notifications").header("Authorization", viewerA.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].type", hasItem("QC_FAILED")));
    }
}
