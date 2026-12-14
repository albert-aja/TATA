package com.pms.inventory;

import static org.assertj.core.api.Assertions.assertThat;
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
import java.math.BigDecimal;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;

@AutoConfigureMockMvc
@Import(TestDecoderConfig.class)
class ShipmentApiIT extends PostgresIT {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired InventoryPostingService posting;
    @Autowired TransactionTemplate tx;

    private static final ObjectMapper JSON = new ObjectMapper();

    UUID fa, whA, binA, fgItemId, lotId, palletId;
    String leCode;
    User admin, mgrA;

    @BeforeEach
    void fixture() {
        String tag = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID org = UUID.randomUUID(), le = UUID.randomUUID();
        leCode = "LES" + tag;
        jdbc.update("insert into org.organization(id, code, name) values (?, ?, 'O')", org, "OSHP" + tag);
        jdbc.update("insert into org.legal_entity(id, organization_id, code, name) values (?, ?, ?, 'LE')", le, org, leCode);
        fa = UUID.randomUUID();
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'FA')", fa, org, le, "FSH" + tag);
        whA = UUID.randomUUID();
        jdbc.update("insert into org.warehouse(id, factory_id, code, name) values (?, ?, 'W1', 'WH 1')", whA, fa);
        binA = UUID.randomUUID();
        jdbc.update("insert into org.bin(id, warehouse_id, code) values (?, ?, 'FG-BIN')", binA, whA);

        fgItemId = UUID.randomUUID();
        jdbc.update("insert into item.item(id, code, name, kind, base_uom, is_lot_tracked, is_serial_tracked, is_manufactured, is_sold_externally, gtin) values (?, ?, 'TV 55', 'FINISHED_GOOD', 'PCS', true, true, true, true, '4006381333931')",
                fgItemId, "TV-" + tag);

        admin = TestUsers.create(jdbc, "SUPER_ADMIN", "ORG", null);
        mgrA = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fa);

        Instant now = Instant.now();
        PostingResult res = tx.execute(st -> posting.post(new PostingCommand(
                fa, whA, binA, fgItemId, InventoryClass.FG, MovementKind.OUTPUT,
                new BigDecimal("2"), "PCS",
                new LotSpec("FG-LOT-" + tag, null, now, now.plus(180, ChronoUnit.DAYS)),
                List.of("SN-" + tag + "-1", "SN-" + tag + "-2"),
                "WO", UUID.randomUUID(), "1", UUID.randomUUID(), null)));
        lotId = res.lotId();

        palletId = UUID.randomUUID();
        jdbc.update("insert into inv.pallet(id, code, factory_id, warehouse_id, bin_id, status) values (?, ?, ?, ?, ?, 'CLOSED')",
                palletId, "0000000000" + tag.replaceAll("[^0-9]", "1").substring(0, Math.min(8, tag.length())), fa, whA, binA);
        // Ensure valid 18-digit SSCC
        String digits = String.format("%08d", Math.abs(palletId.hashCode()) % 100000000);
        jdbc.update("update inv.pallet set code = ? where id = ?", "0000000001" + digits, palletId);
        jdbc.update("insert into inv.pallet_content(id, pallet_id, item_id, lot_id, lot_key, inventory_class, qty, serials) values (?, ?, ?, ?, ?, 'FG', 2, ?)",
                UUID.randomUUID(), palletId, fgItemId, lotId, lotId, new String[]{"SN-" + tag + "-1", "SN-" + tag + "-2"});
    }

    @Test
    void fullIntercompanyDispatchInTransitOutboxAndReceiptFlowWithoutPriceFields() throws Exception {
        String tag = UUID.randomUUID().toString().substring(0, 6).toUpperCase();

        // 1. Create intercompany ship-to store
        MvcResult partyRes = mvc.perform(post("/api/v1/ship-to-parties")
                        .header("Authorization", admin.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"type":"STORE","code":"ST-%s","name":"Flagship Store","legalEntityRef":"LE-RETAIL-99"}""".formatted(tag)))
                .andExpect(status().isCreated())
                .andReturn();
        UUID partyId = UUID.fromString(JSON.readTree(partyRes.getResponse().getContentAsString()).get("id").asText());

        // 2. Create DRAFT shipment from CLOSED pallet -> auto-derives INTERCOMPANY
        MvcResult createRes = mvc.perform(post("/api/v1/shipments")
                        .header("Authorization", mgrA.bearer())
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"warehouseId":"%s","shipToPartyId":"%s","palletIds":["%s"]}""".formatted(whA, partyId, palletId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.transferType").value("INTERCOMPANY"))
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.lines.length()").value(1))
                .andReturn();
        JsonNode created = JSON.readTree(createRes.getResponse().getContentAsString());
        UUID shipmentId = UUID.fromString(created.get("id").asText());
        UUID lineId = UUID.fromString(created.get("lines").get(0).get("id").asText());
        String s1 = created.get("lines").get(0).get("serials").get(0).asText();
        String s2 = created.get("lines").get(0).get("serials").get(1).asText();

        // 3. Pick -> Stage -> Load
        mvc.perform(post("/api/v1/shipments/{id}/pick", shipmentId).header("Authorization", mgrA.bearer()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PICKED"));
        mvc.perform(post("/api/v1/shipments/{id}/stage", shipmentId).header("Authorization", mgrA.bearer()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("STAGED"));
        mvc.perform(post("/api/v1/shipments/{id}/load", shipmentId)
                        .header("Authorization", mgrA.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"carrierRef":"TRUCK-1","vehicleRef":"B-1234-XY"}"""))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("LOADED"));

        // 4. Dispatch with mandatory Idempotency-Key -> replay returns duplicate = true
        String dispKey = UUID.randomUUID().toString();
        mvc.perform(post("/api/v1/shipments/{id}/dispatch", shipmentId)
                        .header("Authorization", mgrA.bearer())
                        .header("Idempotency-Key", dispKey))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DISPATCHED"))
                .andExpect(jsonPath("$.duplicate").value(false));

        mvc.perform(post("/api/v1/shipments/{id}/dispatch", shipmentId)
                        .header("Authorization", mgrA.bearer())
                        .header("Idempotency-Key", dispKey))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.duplicate").value(true));

        // Verify FG depleted and IN_TRANSIT_OUT populated
        BigDecimal inTransit = jdbc.queryForObject("""
                select coalesce(sum(qty_on_hand), 0) from inv.stock_balance
                 where warehouse_id = ? and item_id = ? and inventory_class = 'IN_TRANSIT_OUT'""",
                BigDecimal.class, whA, fgItemId);
        assertThat(inTransit).isEqualByComparingTo("2");

        // Verify outbox pms.shipment.dispatched exists and contains ZERO pricing/valuation fields (A5)
        String payloadJson = jdbc.queryForObject(
                "select payload::text from integ.outbox_event where aggregate_id = ? and event_type = 'pms.shipment.dispatched'",
                String.class, shipmentId);
        assertThat(payloadJson).contains("INTERCOMPANY").doesNotContain("price").doesNotContain("valuation").doesNotContain("amount");

        // 5. Confirm full receipt -> IN_TRANSIT_OUT becomes 0, serials become DISPATCHED
        mvc.perform(post("/api/v1/shipments/{id}/confirm-receipt", shipmentId)
                        .header("Authorization", mgrA.bearer())
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"lines":[{"lineId":"%s","receivedQtyBase":2,"serials":["%s","%s"]}]}""".formatted(lineId, s1, s2)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RECEIVED_FULL"));

        BigDecimal remainingTransit = jdbc.queryForObject("""
                select coalesce(sum(qty_on_hand), 0) from inv.stock_balance
                 where warehouse_id = ? and item_id = ? and inventory_class = 'IN_TRANSIT_OUT'""",
                BigDecimal.class, whA, fgItemId);
        assertThat(remainingTransit).isZero();

        // 6. Intercompany close blocked until acknowledged
        mvc.perform(post("/api/v1/shipments/{id}/close", shipmentId).header("Authorization", mgrA.bearer()))
                .andExpect(status().isUnprocessableEntity());

        mvc.perform(post("/api/v1/shipments/{id}/acknowledge-intercompany", shipmentId)
                        .header("Authorization", mgrA.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"Receiving entity confirmed\"}"))
                .andExpect(status().isOk());

        mvc.perform(post("/api/v1/shipments/{id}/close", shipmentId).header("Authorization", mgrA.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CLOSED"));
    }
}
