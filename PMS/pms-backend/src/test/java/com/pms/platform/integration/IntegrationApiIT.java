package com.pms.platform.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;

@AutoConfigureMockMvc
@Import(TestDecoderConfig.class)
@TestPropertySource(properties = {
        "pms.integration.enabled=true",
        "pms.integration.partner-secrets.sms-test-key=super-secret-hmac-key"
})
class IntegrationApiIT extends PostgresIT {

    private static final String SECRET = "super-secret-hmac-key";
    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired InventoryPostingService posting;
    @Autowired TransactionTemplate tx;

    UUID fa, whA, binA, fgItemId;
    User superAdmin, mgrA;
    String tag;

    @BeforeEach
    void fixture() {
        jdbc.update("delete from integ.shipment_reconciliation");
        jdbc.update("delete from integ.inbox_event");
        jdbc.update("delete from integ.delivery_log");
        jdbc.update("delete from integ.outbox_event");
        jdbc.update("delete from integ.integration_partner");

        tag = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID org = UUID.randomUUID(), le = UUID.randomUUID();
        jdbc.update("insert into org.organization(id, code, name) values (?, ?, 'O')", org, "OINT" + tag);
        jdbc.update("insert into org.legal_entity(id, organization_id, code, name) values (?, ?, ?, 'LE')", le, org, "LEINT" + tag);
        fa = UUID.randomUUID();
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'FA')", fa, org, le, "FINT" + tag);
        whA = UUID.randomUUID();
        jdbc.update("insert into org.warehouse(id, factory_id, code, name) values (?, ?, 'WA', 'WH A')", whA, fa);
        binA = UUID.randomUUID();
        jdbc.update("insert into org.bin(id, warehouse_id, code) values (?, ?, 'B1')", binA, whA);

        fgItemId = UUID.randomUUID();
        jdbc.update("insert into item.item(id, code, name, kind, base_uom, is_lot_tracked, status) values (?, ?, 'TV', 'FINISHED_GOOD', 'PCS', true, 'ACTIVE')",
                fgItemId, "INT-TV-" + tag);

        Instant now = Instant.now();
        tx.executeWithoutResult(st -> posting.post(new PostingCommand(
                fa, whA, binA, fgItemId, InventoryClass.FG, MovementKind.OUTPUT,
                new BigDecimal("10"), "PCS",
                new LotSpec("FG-LOT-" + tag, null, now, now.plus(90, ChronoUnit.DAYS)),
                List.of(), "WO", UUID.randomUUID(), "1", UUID.randomUUID(), null)));

        superAdmin = TestUsers.create(jdbc, "SUPER_ADMIN", "ORG", null);
        mgrA = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fa);
    }

    @Test
    void supportsPartnerManagementHmacReceiptSyncIdempotencyOutboxReplayAndResolution() throws Exception {
        // 1. Factory manager blocked from org-wide integration APIs
        mvc.perform(get("/api/v1/integration/partners").header("Authorization", mgrA.bearer()))
                .andExpect(status().isForbidden());

        // 2. Super admin registers enabled partner
        String partnerCode = "SMS_CORE_" + tag;
        MvcResult partnerRes = mvc.perform(post("/api/v1/integration/partners")
                        .header("Authorization", superAdmin.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"%s","type":"RETAIL_ERP","baseUrl":"http://localhost:8080","enabled":true,"authMode":"HMAC_SHA256","secretRef":"sms-test-key","supportedVersions":"v1"}"""
                                .formatted(partnerCode)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.secretConfigured").value(true))
                .andReturn();
        UUID partnerId = UUID.fromString(JSON.readTree(partnerRes.getResponse().getContentAsString()).get("id").asText());

        // 3. HMAC handshake: bad signature -> 401, valid signature -> 200
        long ts = Instant.now().getEpochSecond();
        mvc.perform(post("/integration/v1/partners/handshake")
                        .header(HmacIntegrationAuth.HEADER_PARTNER, partnerCode)
                        .header(HmacIntegrationAuth.HEADER_TIMESTAMP, Long.toString(ts))
                        .header(HmacIntegrationAuth.HEADER_SIGNATURE, "v1=deadbeef"))
                .andExpect(status().isUnauthorized());

        String validHandshakeSig = HmacIntegrationAuth.sign(SECRET, ts, new byte[0]);
        mvc.perform(post("/integration/v1/partners/handshake")
                        .header(HmacIntegrationAuth.HEADER_PARTNER, partnerCode)
                        .header(HmacIntegrationAuth.HEADER_TIMESTAMP, Long.toString(ts))
                        .header(HmacIntegrationAuth.HEADER_SIGNATURE, validHandshakeSig))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.system").value("pms"))
                .andExpect(jsonPath("$.partnerCode").value(partnerCode));

        // 4. Create, stage, load & dispatch an intercompany shipment -> outbox fans out to partner
        MvcResult partyRes = mvc.perform(post("/api/v1/ship-to-parties")
                        .header("Authorization", superAdmin.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"type":"STORE","code":"ST-%s","name":"Store","legalEntityRef":"LE-RETAIL"}""".formatted(tag)))
                .andExpect(status().isCreated()).andReturn();
        UUID partyId = UUID.fromString(JSON.readTree(partyRes.getResponse().getContentAsString()).get("id").asText());

        UUID lotId = jdbc.queryForObject("select id from inv.lot where lot_no = ?", UUID.class, "FG-LOT-" + tag);
        MvcResult shipRes = mvc.perform(post("/api/v1/shipments")
                        .header("Authorization", mgrA.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"warehouseId":"%s","shipToPartyId":"%s","lines":[{"itemId":"%s","binId":"%s","lotId":"%s","qty":10,"uom":"PCS"}]}"""
                                .formatted(whA, partyId, fgItemId, binA, lotId)))
                .andExpect(status().isCreated()).andReturn();
        JsonNode shipNode = JSON.readTree(shipRes.getResponse().getContentAsString());
        UUID shipId = UUID.fromString(shipNode.get("id").asText());
        UUID lineId = UUID.fromString(shipNode.get("lines").get(0).get("id").asText());

        mvc.perform(post("/api/v1/shipments/{id}/pick", shipId).header("Authorization", mgrA.bearer())).andExpect(status().isOk());
        mvc.perform(post("/api/v1/shipments/{id}/stage", shipId).header("Authorization", mgrA.bearer())).andExpect(status().isOk());
        mvc.perform(post("/api/v1/shipments/{id}/load", shipId).header("Authorization", mgrA.bearer())).andExpect(status().isOk());
        mvc.perform(post("/api/v1/shipments/{id}/dispatch", shipId)
                        .header("Authorization", mgrA.bearer())
                        .header("Idempotency-Key", UUID.randomUUID().toString()))
                .andExpect(status().isOk());

        // Verify partner-routed outbox row was created and test DEAD -> replay
        MvcResult outboxRes = mvc.perform(get("/api/v1/integration/outbox").header("Authorization", superAdmin.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].partnerId").value(partnerId.toString()))
                .andReturn();
        UUID outboxId = UUID.fromString(JSON.readTree(outboxRes.getResponse().getContentAsString()).get(0).get("id").asText());
        jdbc.update("update integ.outbox_event set status = 'DEAD', attempts = 5, last_error = 'conn refused' where id = ?", outboxId);
        mvc.perform(post("/api/v1/integration/outbox/{id}/replay", outboxId).header("Authorization", superAdmin.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.attempts").value(0));

        // 5. Partner fetches shipment sync view & cost digest
        String shipSig = HmacIntegrationAuth.sign(SECRET, ts, new byte[0]);
        mvc.perform(get("/integration/v1/shipments/{id}", shipId)
                        .header(HmacIntegrationAuth.HEADER_PARTNER, partnerCode)
                        .header(HmacIntegrationAuth.HEADER_TIMESTAMP, Long.toString(ts))
                        .header(HmacIntegrationAuth.HEADER_SIGNATURE, shipSig))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DISPATCHED"))
                .andExpect(jsonPath("$.lines[0].qtyBase").value(10));

        mvc.perform(get("/integration/v1/costs/digest")
                        .header(HmacIntegrationAuth.HEADER_PARTNER, partnerCode)
                        .header(HmacIntegrationAuth.HEADER_TIMESTAMP, Long.toString(ts))
                        .header(HmacIntegrationAuth.HEADER_SIGNATURE, shipSig))
                .andExpect(status().isOk());

        // 6. Inbound sms.goods.received with shortage (8 received vs 10 dispatched) -> VARIANCE_OPEN + IN_TRANSIT derecognized
        UUID eventId = UUID.randomUUID();
        byte[] eventBody = """
                {
                  "eventId": "%s",
                  "eventType": "sms.goods.received",
                  "eventVersion": 1,
                  "payload": {
                    "shipment_id": "%s",
                    "external_receipt_id": "%s",
                    "external_receipt_no": "INB-1",
                    "receiver_location_ref": "STORE-1",
                    "receiver_legal_entity_ref": "LE-RETAIL",
                    "transfer_type": "INTERCOMPANY",
                    "intercompany_acknowledged": true,
                    "lines": [{"line_id": "%s", "qty_received": 8, "qty_rejected": 2, "variance_reason": "SHORT"}]
                  }
                }""".formatted(eventId, shipId, UUID.randomUUID(), lineId).getBytes(StandardCharsets.UTF_8);
        String evSig = HmacIntegrationAuth.sign(SECRET, ts, eventBody);

        mvc.perform(post("/integration/v1/events")
                        .header(HmacIntegrationAuth.HEADER_PARTNER, partnerCode)
                        .header(HmacIntegrationAuth.HEADER_TIMESTAMP, Long.toString(ts))
                        .header(HmacIntegrationAuth.HEADER_SIGNATURE, evSig)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(eventBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.duplicate").value(false))
                .andExpect(jsonPath("$.reconciliationStatus").value("VARIANCE_OPEN"));

        // Duplicate replay returns duplicate=true idempotently
        mvc.perform(post("/integration/v1/events")
                        .header(HmacIntegrationAuth.HEADER_PARTNER, partnerCode)
                        .header(HmacIntegrationAuth.HEADER_TIMESTAMP, Long.toString(ts))
                        .header(HmacIntegrationAuth.HEADER_SIGNATURE, evSig)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(eventBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.duplicate").value(true));

        assertThat(jdbc.queryForObject("select status from inv.shipment where id = ?", String.class, shipId))
                .isEqualTo("RECEIVED_PARTIAL");

        // Resolve variance in admin console
        MvcResult reconRes = mvc.perform(get("/api/v1/integration/reconciliations").header("Authorization", superAdmin.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andReturn();
        UUID reconId = UUID.fromString(JSON.readTree(reconRes.getResponse().getContentAsString()).get(0).get("id").asText());

        mvc.perform(post("/api/v1/integration/reconciliations/{id}/resolve", reconId)
                        .header("Authorization", superAdmin.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resolutionNote\":\"Shortage claimed with carrier\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RESOLVED"));
    }
}
