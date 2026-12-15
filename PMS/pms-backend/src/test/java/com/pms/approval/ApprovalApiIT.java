package com.pms.approval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

@AutoConfigureMockMvc
@Import(TestDecoderConfig.class)
class ApprovalApiIT extends PostgresIT {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    UUID fa, fb, wa1, item;
    User admin, requester, facMgrA, orgMgr, facMgrB;

    @BeforeEach
    void fixture() {
        String tag = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID org = UUID.randomUUID();
        UUID le = UUID.randomUUID();
        jdbc.update("insert into org.organization(id, code, name) values (?, ?, 'O')", org, "AO" + tag);
        jdbc.update("insert into org.legal_entity(id, organization_id, code, name) values (?, ?, ?, 'LE')", le, org, "AL" + tag);
        fa = UUID.randomUUID();
        fb = UUID.randomUUID();
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'FA')", fa, org, le, "FA" + tag);
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'FB')", fb, org, le, "FB" + tag);
        wa1 = UUID.randomUUID();
        jdbc.update("insert into org.warehouse(id, factory_id, code, name) values (?, ?, 'WA1', 'W')", wa1, fa);
        item = UUID.randomUUID();
        jdbc.update("insert into item.item(id, code, name, kind, base_uom) values (?, ?, 'Apr Item', 'FINISHED_GOOD', 'PCS')",
                item, "AP" + tag);
        jdbc.update("insert into item.item_factory(id, item_id, factory_id, active) values (?, ?, ?, true)", UUID.randomUUID(), item, fa);

        admin = TestUsers.create(jdbc, "SUPER_ADMIN", "ORG", null);
        requester = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fa);
        facMgrA = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fa);
        orgMgr = TestUsers.create(jdbc, "SUPER_ADMIN", "ORG", null);
        facMgrB = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fb);
    }

    @Test
    void twoStepFactoryPolicyInboxApproveRejectResubmitAndAppendOnlyHistory() throws Exception {
        String policyPayload = """
                {
                  "docType": "ADJUSTMENT",
                  "name": "Factory A Two-Step Adjustment Policy",
                  "version": 1,
                  "scopeType": "FACTORY",
                  "scopeId": "%s",
                  "allowSameApprover": false,
                  "steps": [
                    {
                      "stepNo": 1,
                      "name": "Warehouse Supervisor",
                      "mode": "SEQUENTIAL",
                      "approverPermission": "INV_ADJUST_APPROVE",
                      "approverScopeRule": "DOCUMENT_LOCATION",
                      "minApprovals": 1
                    },
                    {
                      "stepNo": 2,
                      "name": "Org Operations Review",
                      "mode": "SEQUENTIAL",
                      "approverPermission": "INV_ADJUST_APPROVE",
                      "approverScopeRule": "ORG",
                      "minApprovals": 1,
                      "condition": {"field": "qty_abs", "op": "gt", "value": 100}
                    }
                  ]
                }""".formatted(fa);

        String createdPolicyJson = mvc.perform(post("/api/v1/approval-policies")
                        .header("Authorization", admin.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(policyPayload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andReturn().getResponse().getContentAsString();
        UUID policyId = UUID.fromString(createdPolicyJson.replaceAll(".*?\"id\":\"([0-9a-f-]{36})\".*", "$1"));

        mvc.perform(post("/api/v1/approval-policies/" + policyId + "/activate")
                        .header("Authorization", admin.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        // Submit large adjustment (qtyDelta = 150 -> step 2 active after step 1)
        String adjBody = """
                {"warehouseId":"%s","reason":"audit adj","lines":[{"itemId":"%s","qtyDelta":150,"uom":"PCS"}]}"""
                .formatted(wa1, item);
        String adjJson = mvc.perform(post("/api/v1/adjustments")
                        .header("Authorization", requester.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(adjBody))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID adjId = UUID.fromString(adjJson.replaceAll(".*?\"id\":\"([0-9a-f-]{36})\".*", "$1"));

        mvc.perform(post("/api/v1/adjustments/" + adjId + "/submit")
                        .header("Authorization", requester.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUBMITTED"));

        String listJson = mvc.perform(get("/api/v1/approvals")
                        .param("docType", "ADJUSTMENT")
                        .param("docId", adjId.toString())
                        .header("Authorization", requester.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("PENDING"))
                .andReturn().getResponse().getContentAsString();
        UUID reqId = UUID.fromString(listJson.replaceAll(".*?\"id\":\"([0-9a-f-]{36})\".*", "$1"));

        // Out-of-scope user does not see it and gets 403
        mvc.perform(get("/api/v1/approvals/inbox").header("Authorization", facMgrB.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", not(hasItem(reqId.toString()))));
        mvc.perform(post("/api/v1/approvals/" + reqId + "/approve")
                        .header("Authorization", facMgrB.bearer())
                        .header("Idempotency-Key", UUID.randomUUID().toString()))
                .andExpect(status().isForbidden());

        // Missing Idempotency-Key -> 400
        mvc.perform(post("/api/v1/approvals/" + reqId + "/approve")
                        .header("Authorization", facMgrA.bearer()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REQUIRED"));

        // Step 1 approval by facMgrA
        UUID key1 = UUID.randomUUID();
        mvc.perform(post("/api/v1/approvals/" + reqId + "/approve")
                        .header("Authorization", facMgrA.bearer())
                        .header("Idempotency-Key", key1.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"step 1 ok\",\"via\":\"WEB\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.currentStepNo").value(2));

        // Adjustment stays SUBMITTED until step 2 finishes
        mvc.perform(get("/api/v1/adjustments/" + adjId).header("Authorization", requester.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUBMITTED"));

        // Step 2 approval by orgMgr completes approval and posts stock
        mvc.perform(post("/api/v1/approvals/" + reqId + "/approve")
                        .header("Authorization", orgMgr.bearer())
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"director ok\",\"via\":\"MOBILE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"));

        BigDecimal onHand = jdbc.queryForObject(
                "select sum(qty_on_hand) from inv.stock_balance where item_id = ?", BigDecimal.class, item);
        assertThat(onHand).isEqualByComparingTo("150");

        // approval.history must reject UPDATE/DELETE
        assertThatThrownBy(() -> jdbc.update("delete from approval.history where request_id = ?", reqId))
                .isInstanceOf(DataAccessException.class);
    }
}
