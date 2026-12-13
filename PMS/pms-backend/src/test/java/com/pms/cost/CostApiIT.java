package com.pms.cost;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.hasSize;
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
class CostApiIT extends PostgresIT {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    private static final ObjectMapper JSON = new ObjectMapper();

    UUID fa, wsId, rmId, fgId;
    User admin, approver;

    @BeforeEach
    void fixture() {
        String tag = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID org = UUID.randomUUID(), le = UUID.randomUUID();
        jdbc.update("insert into org.organization(id, code, name) values (?, ?, 'O')", org, "OCST" + tag);
        jdbc.update("insert into org.legal_entity(id, organization_id, code, name) values (?, ?, ?, 'LE')", le, org, "LECST" + tag);
        fa = UUID.randomUUID();
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'FA')", fa, org, le, "FC" + tag);
        wsId = UUID.randomUUID();
        jdbc.update("insert into org.workstation(id, factory_id, code, name, type) values (?, ?, ?, 'Line 1', 'ASSEMBLY')",
                wsId, fa, "WS-" + tag);

        rmId = UUID.randomUUID();
        fgId = UUID.randomUUID();
        jdbc.update("insert into item.item(id, code, name, kind, base_uom, is_purchased) values (?, ?, 'Raw Aluminum', 'RAW_MATERIAL', 'KG', true)",
                rmId, "RM-" + tag);
        jdbc.update("insert into item.item(id, code, name, kind, base_uom, is_serial_tracked, is_manufactured, cost_granularity) values (?, ?, 'Bracket', 'FINISHED_GOOD', 'PCS', true, true, 'UNIT')",
                fgId, "FG-" + tag);

        UUID bomId = UUID.randomUUID(), bomVerId = UUID.randomUUID();
        jdbc.update("insert into bom.bom(id, item_id) values (?, ?)", bomId, fgId);
        jdbc.update("insert into bom.bom_version(id, bom_id, version_no, base_qty, base_uom, yield_pct, status) values (?, ?, 1, 1, 'PCS', 100, 'APPROVED')",
                bomVerId, bomId);
        jdbc.update("insert into bom.bom_line(id, bom_version_id, line_no, component_item_id, qty_per_base, uom, scrap_pct, issue_method) values (?, ?, 1, ?, 2, 'KG', 0, 'MANUAL')",
                UUID.randomUUID(), bomVerId, rmId);

        UUID rtgId = UUID.randomUUID(), rtgVerId = UUID.randomUUID();
        jdbc.update("insert into rtg.routing(id, item_id) values (?, ?)", rtgId, fgId);
        jdbc.update("insert into rtg.routing_version(id, routing_id, version_no, status) values (?, ?, 1, 'APPROVED')",
                rtgVerId, rtgId);
        UUID opId = UUID.randomUUID();
        jdbc.update("insert into rtg.routing_operation(id, routing_version_id, seq, name, workstation_type, setup_min, run_min_per_unit) values (?, ?, 10, 'Press', 'ASSEMBLY', 0, 30)",
                opId, rtgVerId);
        jdbc.update("insert into rtg.factory_operation_ws(id, routing_operation_id, factory_id, workstation_id) values (?, ?, ?, ?)",
                UUID.randomUUID(), opId, fa, wsId);

        admin = TestUsers.create(jdbc, "SUPER_ADMIN", "ORG", null);
        approver = TestUsers.create(jdbc, "SUPER_ADMIN", "FACTORY", fa);
    }

    @Test
    void ratesOverheadRollupApprovalOutboxImmutabilityAndCorrectionWorkEndToEnd() throws Exception {
        String today = LocalDate.now().toString();

        // 1. Create, submit, maker-checker check, and approve LABOR rate
        MvcResult rateRes = mvc.perform(post("/api/v1/cost/rates")
                        .header("Authorization", admin.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"factoryId":"%s","rateType":"LABOR","workstationId":"%s","ratePerHour":50000,"currency":"IDR","effectiveFrom":"%s"}"""
                                .formatted(fa, wsId, today)))
                .andExpect(status().isCreated())
                .andReturn();
        UUID rateId = UUID.fromString(JSON.readTree(rateRes.getResponse().getContentAsString()).get("id").asText());

        mvc.perform(post("/api/v1/cost/rates/{id}/submit", rateId).header("Authorization", admin.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUBMITTED"));

        // Self-approval blocked
        mvc.perform(post("/api/v1/cost/rates/{id}/approve", rateId).header("Authorization", admin.bearer()))
                .andExpect(status().isUnprocessableEntity());

        mvc.perform(post("/api/v1/cost/rates/{id}/approve", rateId).header("Authorization", approver.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("EFFECTIVE"));

        // DB immutability trigger forbids changing approved rate values
        assertThatThrownBy(() -> jdbc.update("update cost.cost_rate set rate_per_hour = 99 where id = ?", rateId))
                .isInstanceOf(DataAccessException.class);

        // 2. Overhead pool & rule
        MvcResult poolRes = mvc.perform(post("/api/v1/cost/overhead-pools")
                        .header("Authorization", admin.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"factoryId":"%s","code":"UTILITIES","name":"Factory Utilities"}""".formatted(fa)))
                .andExpect(status().isCreated())
                .andReturn();
        UUID poolId = UUID.fromString(JSON.readTree(poolRes.getResponse().getContentAsString()).get("id").asText());

        MvcResult ruleRes = mvc.perform(post("/api/v1/cost/overhead-pools/{id}/rules", poolId)
                        .header("Authorization", admin.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"allocationBasis":"LABOR_HOURS","ratePerBasisUnit":10000,"currency":"IDR","effectiveFrom":"%s"}"""
                                .formatted(today)))
                .andExpect(status().isCreated())
                .andReturn();
        UUID ruleId = UUID.fromString(JSON.readTree(ruleRes.getResponse().getContentAsString()).get("id").asText());
        mvc.perform(post("/api/v1/cost/overhead-rules/{id}/submit", ruleId).header("Authorization", admin.bearer()))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/cost/overhead-rules/{id}/approve", ruleId).header("Authorization", approver.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("EFFECTIVE"));

        // 3. Roll up standard cost revision:
        // Material: 2 KG * 15000 = 30000; Labor: 0.5 hr * 50000 = 25000; Overhead: 0.5 hr * 10000 = 5000 => 60000
        MvcResult revRes = mvc.perform(post("/api/v1/cost/standards/rollup")
                        .header("Authorization", admin.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "factoryId":"%s",
                                  "itemId":"%s",
                                  "effectiveFrom":"%s",
                                  "costingBasis":"MANUFACTURED",
                                  "lotSizeBasis":10,
                                  "currency":"IDR",
                                  "componentPrices":{"%s":{"unitPrice":15000,"priceSource":"LAST_PURCHASE"}}
                                }""".formatted(fa, fgId, today, rmId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.elements", hasSize(3)))
                .andExpect(jsonPath("$.totalPerBaseUom").value(60000))
                .andReturn();
        JsonNode revJson = JSON.readTree(revRes.getResponse().getContentAsString());
        UUID revId = UUID.fromString(revJson.get("revisionId").asText());
        UUID seriesId = UUID.fromString(revJson.get("seriesId").asText());

        mvc.perform(post("/api/v1/cost/standards/{id}/submit", revId).header("Authorization", admin.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUBMITTED"));
        mvc.perform(post("/api/v1/cost/standards/{id}/approve", revId).header("Authorization", approver.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("EFFECTIVE"));

        // Outbox published standard_revision
        Integer publishedCount = jdbc.queryForObject(
                "select count(*) from integ.outbox_event where aggregate_id = ? and event_type = 'pms.cost.standard_revision.published'",
                Integer.class, seriesId);
        assertThat(publishedCount).isEqualTo(1);

        // 4. Correction revision supersedes rev 1 and publishes correction_published
        MvcResult corrRes = mvc.perform(post("/api/v1/cost/standards")
                        .header("Authorization", admin.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "factoryId":"%s",
                                  "itemId":"%s",
                                  "effectiveFrom":"%s",
                                  "kind":"CORRECTION",
                                  "costingBasis":"MANUFACTURED",
                                  "correctsRevisionId":"%s",
                                  "reason":"Correct alloy price",
                                  "elements":[
                                    {"costElement":"MATERIAL","componentItemId":"%s","qtyPerBase":2,"unitPriceOrRate":16000,"priceSource":"MANUAL"}
                                  ]
                                }""".formatted(fa, fgId, today, revId, rmId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.revisionNo").value(2))
                .andReturn();
        UUID corrId = UUID.fromString(JSON.readTree(corrRes.getResponse().getContentAsString()).get("revisionId").asText());
        mvc.perform(post("/api/v1/cost/standards/{id}/submit", corrId).header("Authorization", admin.bearer()))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/cost/standards/{id}/approve", corrId).header("Authorization", approver.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("EFFECTIVE"));

        mvc.perform(get("/api/v1/cost/standards/{id}", revId).header("Authorization", admin.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUPERSEDED"));

        Integer corrPublished = jdbc.queryForObject(
                "select count(*) from integ.outbox_event where aggregate_id = ? and event_type = 'pms.cost.correction_published'",
                Integer.class, seriesId);
        assertThat(corrPublished).isEqualTo(1);
    }
}
