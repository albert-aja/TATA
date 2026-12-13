package com.pms.qc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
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
import java.nio.charset.StandardCharsets;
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

@AutoConfigureMockMvc
@Import(TestDecoderConfig.class)
class QcIsolationIT extends PostgresIT {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    private static final ObjectMapper JSON = new ObjectMapper();

    UUID fa, fb, itemId, planId, inspBId, attBId, checkBId;
    User admin, mgrA, mgrB, viewerA, inspectorWithoutOverride;

    @BeforeEach
    void fixture() throws Exception {
        String tag = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID org = UUID.randomUUID(), le = UUID.randomUUID();
        jdbc.update("insert into org.organization(id, code, name) values (?, ?, 'O')", org, "OQCI" + tag);
        jdbc.update("insert into org.legal_entity(id, organization_id, code, name) values (?, ?, ?, 'LE')", le, org, "LQCI" + tag);
        fa = UUID.randomUUID();
        fb = UUID.randomUUID();
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'FA')", fa, org, le, "QIA" + tag);
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'FB')", fb, org, le, "QIB" + tag);

        itemId = UUID.randomUUID();
        jdbc.update("insert into item.item(id, code, name, kind, base_uom) values (?, ?, 'Coil', 'RAW_MATERIAL', 'PCS')",
                itemId, "QCI-" + tag);

        admin = TestUsers.create(jdbc, "SUPER_ADMIN", "ORG", null);
        mgrA = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fa);
        mgrB = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fb);
        viewerA = TestUsers.create(jdbc, "VIEWER", "FACTORY", fa);

        // Custom role with QC_VIEW + QC_INSPECT + QC_PLAN_MANAGE (at factory A only, no QC_OVERRIDE)
        UUID customRole = UUID.randomUUID();
        jdbc.update("insert into iam.role(id, code, name, system_role) values (?, ?, 'Inspector', false)",
                customRole, "INSP_" + tag);
        jdbc.update("""
                insert into iam.role_permission(role_id, permission_code)
                select ?, p.code from (values ('QC_VIEW'), ('QC_INSPECT'), ('QC_PLAN_MANAGE')) as p(code)""", customRole);
        inspectorWithoutOverride = TestUsers.create(jdbc, "INSP_" + tag, "FACTORY", fa);

        MvcResult planRes = mvc.perform(post("/api/v1/qc/plans")
                        .header("Authorization", admin.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "code": "ISO-%s",
                                  "name": "Isolation Check",
                                  "appliesTo": "IN_PROCESS",
                                  "itemId": "%s",
                                  "checklistItems": [
                                    {"seq": 1, "description": "Visual", "checkType": "PASS_FAIL", "critical": false, "required": true}
                                  ]
                                }""".formatted(tag, itemId)))
                .andExpect(status().isCreated())
                .andReturn();
        planId = UUID.fromString(JSON.readTree(planRes.getResponse().getContentAsString()).get("id").asText());
        mvc.perform(post("/api/v1/qc/plans/{id}/activate", planId).header("Authorization", admin.bearer()))
                .andExpect(status().isOk());

        MvcResult inspRes = mvc.perform(post("/api/v1/qc/inspections")
                        .header("Authorization", mgrB.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "factoryId": "%s",
                                  "inspectionType": "IN_PROCESS",
                                  "subjectType": "WO_OPERATION",
                                  "subjectId": "%s",
                                  "itemId": "%s"
                                }""".formatted(fb, UUID.randomUUID(), itemId)))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode inspNode = JSON.readTree(inspRes.getResponse().getContentAsString());
        inspBId = UUID.fromString(inspNode.get("id").asText());
        checkBId = UUID.fromString(inspNode.get("checklist").get(0).get("checklistItemId").asText());

        MockMultipartFile file = new MockMultipartFile("file", "b.jpg", "image/jpeg", "img".getBytes(StandardCharsets.UTF_8));
        MvcResult attRes = mvc.perform(multipart("/api/v1/qc/inspections/{id}/attachments", inspBId)
                        .file(file)
                        .header("Authorization", mgrB.bearer()))
                .andExpect(status().isCreated())
                .andReturn();
        attBId = UUID.fromString(JSON.readTree(attRes.getResponse().getContentAsString()).get("id").asText());
    }

    @Test
    void crossFactoryAccessReturns404AndMissingPermissionsReturn403() throws Exception {
        // Factory A manager cannot view, write results, upload, or download Factory B inspections/attachments -> 404
        mvc.perform(get("/api/v1/qc/inspections/{id}", inspBId).header("Authorization", mgrA.bearer()))
                .andExpect(status().isNotFound());
        mvc.perform(put("/api/v1/qc/inspections/{id}/results", inspBId)
                        .header("Authorization", mgrA.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"results":[{"checklistItemId":"%s","result":"PASS"}]}""".formatted(checkBId)))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/qc/attachments/{id}/download", attBId).header("Authorization", mgrA.bearer()))
                .andExpect(status().isNotFound());

        // VIEWER (QC_VIEW only) cannot create inspection -> 403
        mvc.perform(post("/api/v1/qc/inspections")
                        .header("Authorization", viewerA.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "factoryId": "%s",
                                  "inspectionType": "IN_PROCESS",
                                  "subjectType": "WO_OPERATION",
                                  "subjectId": "%s",
                                  "itemId": "%s"
                                }""".formatted(fa, UUID.randomUUID(), itemId)))
                .andExpect(status().isForbidden());

        // Factory-scoped QC_PLAN_MANAGE (not org-wide) cannot create global plan or defect code -> 403
        mvc.perform(post("/api/v1/qc/defect-codes")
                        .header("Authorization", inspectorWithoutOverride.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"NO-ORG","name":"X","category":"VISUAL","defaultSeverity":"MINOR"}"""))
                .andExpect(status().isForbidden());

        // Inspector without QC_OVERRIDE cannot complete as CONDITIONAL -> 403
        MvcResult inspARes = mvc.perform(post("/api/v1/qc/inspections")
                        .header("Authorization", inspectorWithoutOverride.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "factoryId": "%s",
                                  "inspectionType": "IN_PROCESS",
                                  "subjectType": "WO_OPERATION",
                                  "subjectId": "%s",
                                  "itemId": "%s"
                                }""".formatted(fa, UUID.randomUUID(), itemId)))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode inspA = JSON.readTree(inspARes.getResponse().getContentAsString());
        String inspAId = inspA.get("id").asText();
        String checkAId = inspA.get("checklist").get(0).get("checklistItemId").asText();

        mvc.perform(put("/api/v1/qc/inspections/{id}/results", inspAId)
                        .header("Authorization", inspectorWithoutOverride.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"results":[{"checklistItemId":"%s","result":"PASS"}]}""".formatted(checkAId)))
                .andExpect(status().isOk());

        mvc.perform(post("/api/v1/qc/inspections/{id}/complete", inspAId)
                        .header("Authorization", inspectorWithoutOverride.bearer())
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"outcome\":\"CONDITIONAL\",\"decisionNote\":\"Need waiver\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }
}
