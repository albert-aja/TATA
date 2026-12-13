package com.pms.qc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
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
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;

@AutoConfigureMockMvc
@Import(TestDecoderConfig.class)
class QcApiIT extends PostgresIT {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired InventoryPostingService posting;
    @Autowired TransactionTemplate tx;

    private static final ObjectMapper JSON = new ObjectMapper();

    UUID fa, whA, binA, itemId, categoryId;
    User admin, mgrA, viewerA;

    @BeforeEach
    void fixture() {
        String tag = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID org = UUID.randomUUID(), le = UUID.randomUUID();
        jdbc.update("insert into org.organization(id, code, name) values (?, ?, 'O')", org, "OQC" + tag);
        jdbc.update("insert into org.legal_entity(id, organization_id, code, name) values (?, ?, ?, 'LE')", le, org, "LQC" + tag);
        fa = UUID.randomUUID();
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'FA')", fa, org, le, "FQC" + tag);
        whA = UUID.randomUUID();
        jdbc.update("insert into org.warehouse(id, factory_id, code, name) values (?, ?, 'W1', 'W1')", whA, fa);
        binA = UUID.randomUUID();
        jdbc.update("insert into org.bin(id, warehouse_id, code) values (?, ?, 'B1')", binA, whA);

        categoryId = UUID.randomUUID();
        jdbc.update("insert into item.category(id, code, name) values (?, ?, 'Metals')", categoryId, "CAT-" + tag);

        itemId = UUID.randomUUID();
        jdbc.update("""
                insert into item.item(id, code, name, kind, category_id, base_uom, is_lot_tracked)
                values (?, ?, 'Alloy Rod', 'RAW_MATERIAL', ?, 'PCS', true)""",
                itemId, "QC-" + tag, categoryId);
        jdbc.update("insert into item.item_factory(id, item_id, factory_id, active) values (?, ?, ?, true)", UUID.randomUUID(), itemId, fa);

        admin = TestUsers.create(jdbc, "SUPER_ADMIN", "ORG", null);
        mgrA = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fa);
        viewerA = TestUsers.create(jdbc, "VIEWER", "FACTORY", fa);
    }

    @Test
    void planLifecycleDefectCodesResultsPhotosCompletionIdempotencyAndExpiryExtension() throws Exception {
        // 1. Defect code list + create
        mvc.perform(get("/api/v1/qc/defect-codes").header("Authorization", viewerA.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].code", hasItem("DIM-OUT")));

        String codeTag = "DC-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        MvcResult dcRes = mvc.perform(post("/api/v1/qc/defect-codes")
                        .header("Authorization", admin.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"%s","name":"Hardness fail","category":"MATERIAL","defaultSeverity":"CRITICAL"}"""
                                .formatted(codeTag)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value(codeTag))
                .andReturn();
        String defectCodeId = JSON.readTree(dcRes.getResponse().getContentAsString()).get("id").asText();

        // 2. Plan create -> update draft -> activate -> new version -> archive
        String planCode = "QP-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        MvcResult planRes = mvc.perform(post("/api/v1/qc/plans")
                        .header("Authorization", admin.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "code": "%s",
                                  "name": "Final Rod Check",
                                  "appliesTo": "FINAL",
                                  "itemId": "%s",
                                  "checklistItems": [
                                    {"seq": 1, "description": "Diameter mm", "checkType": "NUMERIC", "specMin": 9.5, "specMax": 10.5, "uom": "mm", "critical": true, "required": true},
                                    {"seq": 2, "description": "Surface clean", "checkType": "PASS_FAIL", "critical": false, "required": true}
                                  ]
                                }""".formatted(planCode, itemId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.checklistItems", hasSize(2)))
                .andReturn();
        String planId = JSON.readTree(planRes.getResponse().getContentAsString()).get("id").asText();

        mvc.perform(post("/api/v1/qc/plans/{id}/activate", planId)
                        .header("Authorization", admin.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        MvcResult v2Res = mvc.perform(post("/api/v1/qc/plans/{id}/new-version", planId)
                        .header("Authorization", admin.bearer()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.planVersion").value(2))
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andReturn();
        String planV2Id = JSON.readTree(v2Res.getResponse().getContentAsString()).get("id").asText();

        mvc.perform(post("/api/v1/qc/plans/{id}/archive", planV2Id)
                        .header("Authorization", admin.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ARCHIVED"));

        // 3. Create expired lot and open FINAL inspection
        UUID expiredLot = tx.execute(s -> posting.post(new PostingCommand(
                fa, whA, binA, itemId, InventoryClass.FG, MovementKind.OUTPUT,
                BigDecimal.TEN, "PCS", new LotSpec("LOT-EXP-QC", null,
                        Instant.now().minus(10, ChronoUnit.DAYS),
                        Instant.now().minus(1, ChronoUnit.DAYS)),
                null, "WO_OUTPUT", UUID.randomUUID(), "1", UUID.randomUUID(), null)).lotId());
        jdbc.update("update inv.lot set status = 'EXPIRED' where id = ?", expiredLot);

        MvcResult inspRes = mvc.perform(post("/api/v1/qc/inspections")
                        .header("Authorization", mgrA.bearer())
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "factoryId": "%s",
                                  "inspectionType": "FINAL",
                                  "subjectType": "LOT",
                                  "subjectId": "%s",
                                  "itemId": "%s",
                                  "lotId": "%s",
                                  "sampleQty": 2,
                                  "uom": "PCS"
                                }""".formatted(fa, expiredLot, itemId, expiredLot)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.checklist", hasSize(2)))
                .andReturn();
        JsonNode inspJson = JSON.readTree(inspRes.getResponse().getContentAsString());
        String inspId = inspJson.get("id").asText();
        String item1Id = inspJson.get("checklist").get(0).get("checklistItemId").asText();
        String item2Id = inspJson.get("checklist").get(1).get("checklistItemId").asText();

        // Missing required checklist items blocks completion
        mvc.perform(post("/api/v1/qc/inspections/{id}/complete", inspId)
                        .header("Authorization", mgrA.bearer())
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"outcome\":\"PASSED\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("REQUIRED_CHECKLIST_INCOMPLETE"));

        // Out-of-spec PASS rejected
        mvc.perform(put("/api/v1/qc/inspections/{id}/results", inspId)
                        .header("Authorization", mgrA.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"results":[{"checklistItemId":"%s","valueNumeric":12.0,"result":"PASS"}]}"""
                                .formatted(item1Id)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("NUMERIC_OUT_OF_SPEC"));

        // Record valid passing results + upload photo
        mvc.perform(put("/api/v1/qc/inspections/{id}/results", inspId)
                        .header("Authorization", mgrA.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"results":[
                                  {"checklistItemId":"%s","valueNumeric":10.1},
                                  {"checklistItemId":"%s","result":"PASS","note":"Clean"}
                                ]}""".formatted(item1Id, item2Id)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.checklist[0].result").value("PASS"));

        byte[] imgBytes = "fake-png-bytes".getBytes(StandardCharsets.UTF_8);
        MockMultipartFile file = new MockMultipartFile("file", "surface.png", "image/png", imgBytes);
        MvcResult attRes = mvc.perform(multipart("/api/v1/qc/inspections/{id}/attachments", inspId)
                        .file(file)
                        .header("Authorization", mgrA.bearer()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.fileName").value("surface.png"))
                .andReturn();
        String attId = JSON.readTree(attRes.getResponse().getContentAsString()).get("id").asText();

        mvc.perform(get("/api/v1/qc/attachments/{id}/download", attId)
                        .header("Authorization", viewerA.bearer()))
                .andExpect(status().isOk())
                .andExpect(content().bytes(imgBytes));

        // Record critical defect -> PASSED is blocked, CONDITIONAL with QC_OVERRIDE + expiry extension succeeds
        mvc.perform(post("/api/v1/qc/inspections/{id}/defects", inspId)
                        .header("Authorization", mgrA.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"defectCodeId":"%s","qty":1,"note":"Minor edge burr"}"""
                                .formatted(defectCodeId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.defects", hasSize(1)));

        mvc.perform(post("/api/v1/qc/inspections/{id}/complete", inspId)
                        .header("Authorization", mgrA.bearer())
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"outcome\":\"PASSED\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("CRITICAL_QC_FAILURE"));

        Instant futureExpiry = Instant.now().plus(60, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        UUID completeKey = UUID.randomUUID();
        String completeBody = """
                {
                  "outcome": "CONDITIONAL",
                  "decisionNote": "Re-test passed; rework trimmed burr and extended shelf life",
                  "extendExpiresAt": "%s"
                }""".formatted(futureExpiry);

        mvc.perform(post("/api/v1/qc/inspections/{id}/complete", inspId)
                        .header("Authorization", mgrA.bearer())
                        .header("Idempotency-Key", completeKey.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(completeBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONDITIONAL"))
                .andExpect(jsonPath("$.lotStatus").value("AVAILABLE"))
                .andExpect(jsonPath("$.duplicate").value(false));

        // Idempotent replay returns duplicate = true; same key with different outcome returns 409
        mvc.perform(post("/api/v1/qc/inspections/{id}/complete", inspId)
                        .header("Authorization", mgrA.bearer())
                        .header("Idempotency-Key", completeKey.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(completeBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.duplicate").value(true));

        mvc.perform(post("/api/v1/qc/inspections/{id}/complete", inspId)
                        .header("Authorization", mgrA.bearer())
                        .header("Idempotency-Key", completeKey.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"outcome\":\"FAILED\",\"decisionNote\":\"Changed\"}"))
                .andExpect(status().isConflict());

        // Pagination header check
        mvc.perform(get("/api/v1/qc/inspections")
                        .param("page", "0")
                        .param("size", "10")
                        .header("Authorization", viewerA.bearer()))
                .andExpect(status().isOk())
                .andExpect(header().exists("X-Total-Count"))
                .andExpect(jsonPath("$", hasSize(1)));

        String lotStatus = jdbc.queryForObject("select status from inv.lot where id = ?", String.class, expiredLot);
        assertThat(lotStatus).isEqualTo("AVAILABLE");
    }
}
