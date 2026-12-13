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
class RecallApiIT extends PostgresIT {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired InventoryPostingService posting;
    @Autowired TransactionTemplate tx;

    private static final ObjectMapper JSON = new ObjectMapper();

    UUID fa, whA, binA, rmItemId, fgItemId, rmLotId, fgLotId, woId;
    User mgrA, mgrB, viewerA;

    @BeforeEach
    void fixture() {
        String tag = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID org = UUID.randomUUID(), le = UUID.randomUUID();
        jdbc.update("insert into org.organization(id, code, name) values (?, ?, 'O')", org, "ORCL" + tag);
        jdbc.update("insert into org.legal_entity(id, organization_id, code, name) values (?, ?, ?, 'LE')", le, org, "LRCL" + tag);
        fa = UUID.randomUUID();
        UUID fb = UUID.randomUUID();
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'FA')", fa, org, le, "FRA" + tag);
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'FB')", fb, org, le, "FRB" + tag);
        whA = UUID.randomUUID();
        jdbc.update("insert into org.warehouse(id, factory_id, code, name) values (?, ?, 'W1', 'W1')", whA, fa);
        binA = UUID.randomUUID();
        jdbc.update("insert into org.bin(id, warehouse_id, code) values (?, ?, 'B1')", binA, whA);

        rmItemId = UUID.randomUUID();
        fgItemId = UUID.randomUUID();
        jdbc.update("insert into item.item(id, code, name, kind, base_uom, is_lot_tracked) values (?, ?, 'Resin', 'RAW_MATERIAL', 'PCS', true)",
                rmItemId, "RMR-" + tag);
        jdbc.update("insert into item.item(id, code, name, kind, base_uom, is_lot_tracked) values (?, ?, 'Casing', 'FINISHED_GOOD', 'PCS', true)",
                fgItemId, "FGR-" + tag);
        jdbc.update("insert into item.item_factory(id, item_id, factory_id, active) values (?, ?, ?, true)", UUID.randomUUID(), rmItemId, fa);
        jdbc.update("insert into item.item_factory(id, item_id, factory_id, active) values (?, ?, ?, true)", UUID.randomUUID(), fgItemId, fa);

        rmLotId = tx.execute(s -> posting.post(new PostingCommand(
                fa, whA, binA, rmItemId, InventoryClass.RAW, MovementKind.RECEIPT,
                BigDecimal.TEN, "PCS", new LotSpec("RM-BAD-" + tag, null, null, null),
                null, "TEST_RECEIPT", UUID.randomUUID(), "1", UUID.randomUUID(), null)).lotId());
        fgLotId = tx.execute(s -> posting.post(new PostingCommand(
                fa, whA, binA, fgItemId, InventoryClass.FG, MovementKind.OUTPUT,
                new BigDecimal("4"), "PCS", new LotSpec("FG-AFFECTED-" + tag, null, null, null),
                null, "TEST_OUTPUT", UUID.randomUUID(), "1", UUID.randomUUID(), null)).lotId());

        // Link RM lot -> WO -> FG lot in wo.wo_movement
        woId = UUID.randomUUID();
        UUID reqId = UUID.randomUUID();
        jdbc.update("""
                insert into wo.work_order(id, no, factory_id, item_id, item_code, item_name, planned_qty, uom, planned_base_qty, status)
                values (?, ?, ?, ?, 'FG', 'Casing', 4, 'PCS', 4, 'COMPLETED')""", woId, "WO-RCL-" + tag, fa, fgItemId);
        jdbc.update("""
                insert into wo.wo_material_requirement(id, wo_id, line_no, component_item_id, component_code, component_name, required_qty, uom, issue_method)
                values (?, ?, 1, ?, 'RM', 'Resin', 4, 'PCS', 'MANUAL')""", reqId, woId, rmItemId);
        UUID b1 = UUID.randomUUID(), b2 = UUID.randomUUID();
        jdbc.update("""
                insert into wo.wo_movement(id, wo_id, kind, batch_id, line_idx, doc_no, requirement_id, item_id, item_code, lot_id, lot_no, qty, uom, qty_base)
                values (?, ?, 'ISSUE', ?, 1, 'ISS-1', ?, ?, 'RM', ?, 'RM-BAD', 4, 'PCS', 4)""",
                UUID.randomUUID(), woId, b1, reqId, rmItemId, rmLotId);
        jdbc.update("""
                insert into wo.wo_movement(id, wo_id, kind, batch_id, line_idx, doc_no, item_id, item_code, lot_id, lot_no, qty, uom, qty_base)
                values (?, ?, 'OUTPUT', ?, 1, 'OUT-1', ?, 'FG', ?, 'FG-AFFECTED', 4, 'PCS', 4)""",
                UUID.randomUUID(), woId, b2, fgItemId, fgLotId);

        mgrA = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fa);
        mgrB = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fb);
        viewerA = TestUsers.create(jdbc, "VIEWER", "FACTORY", fa);
    }

    @Test
    void recallTracesDownstreamWoAndFgLotsQuarantinesAllAndEnforcesAppendOnlyLog() throws Exception {
        MvcResult createRes = mvc.perform(post("/api/v1/qc/recalls")
                        .header("Authorization", mgrA.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "factoryId": "%s",
                                  "severity": "CRITICAL",
                                  "reason": "Contaminated resin batch",
                                  "runTrace": true,
                                  "subjects": [{"subjectType": "LOT", "subjectId": "%s"}]
                                }""".formatted(fa, rmLotId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.subjects", hasSize(1)))
                .andExpect(jsonPath("$.findings[*].locationType", hasItem("WO")))
                .andExpect(jsonPath("$.findings[*].locationType", hasItem("WAREHOUSE")))
                .andReturn();
        JsonNode created = JSON.readTree(createRes.getResponse().getContentAsString());
        String recallId = created.get("id").asText();

        // Cross-factory access returns 404
        mvc.perform(get("/api/v1/qc/recalls/{id}", recallId).header("Authorization", mgrB.bearer()))
                .andExpect(status().isNotFound());

        // Cannot close while findings remain in FOUND status (without force+QC_OVERRIDE)
        mvc.perform(post("/api/v1/qc/recalls/{id}/close", recallId)
                        .header("Authorization", mgrA.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"closureNote\":\"Done\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("RECALL_FINDINGS_OPEN"));

        // Quarantine transitions both RM and downstream FG lots to QUARANTINE
        MvcResult qRes = mvc.perform(post("/api/v1/qc/recalls/{id}/quarantine", recallId)
                        .header("Authorization", mgrA.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Hold all affected stock\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTION_IN_PROGRESS"))
                .andReturn();

        assertThat(jdbc.queryForObject("select status from inv.lot where id = ?", String.class, rmLotId)).isEqualTo("QUARANTINE");
        assertThat(jdbc.queryForObject("select status from inv.lot where id = ?", String.class, fgLotId)).isEqualTo("QUARANTINE");

        // Update any remaining finding (e.g., WO finding if lot_id on WO was non-null it is QUARANTINED; update finding 0 explicitly to DISPOSED)
        String firstFindingId = JSON.readTree(qRes.getResponse().getContentAsString()).get("findings").get(0).get("id").asText();
        mvc.perform(put("/api/v1/qc/recalls/{id}/findings/{fid}", recallId, firstFindingId)
                        .header("Authorization", mgrA.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"DISPOSED\",\"note\":\"Destroyed\"}"))
                .andExpect(status().isOk());

        // Close cleanly
        mvc.perform(post("/api/v1/qc/recalls/{id}/close", recallId)
                        .header("Authorization", mgrA.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"closureNote\":\"All stock quarantined and reconciled\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CLOSED"));

        // Append-only recall_log trigger check
        assertThat(org.assertj.core.api.Assertions.catchThrowable(() ->
                jdbc.update("delete from qc.recall_log where recall_id = ?", UUID.fromString(recallId))))
                .isNotNull();

        mvc.perform(get("/api/v1/qc/recalls").header("Authorization", viewerA.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)));
    }
}
