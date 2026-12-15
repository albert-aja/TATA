package com.pms.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.pms.support.PostgresIT;
import com.pms.support.TestDecoderConfig;
import com.pms.support.TestUsers;
import com.pms.support.TestUsers.User;
import java.math.BigDecimal;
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
import org.springframework.transaction.support.TransactionTemplate;

@AutoConfigureMockMvc
@Import(TestDecoderConfig.class)
class TransferAndStockCountApiIT extends PostgresIT {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired InventoryPostingService posting;
    @Autowired TransactionTemplate tx;

    UUID fa, w1, w2, b1, b2, itemId;
    User mgr1, mgr2, viewer;

    @BeforeEach
    void fixture() {
        String tag = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID org = UUID.randomUUID(), le = UUID.randomUUID();
        jdbc.update("insert into org.organization(id, code, name) values (?, ?, 'O')", org, "OTC" + tag);
        jdbc.update("insert into org.legal_entity(id, organization_id, code, name) values (?, ?, ?, 'LE')", le, org, "LTC" + tag);
        fa = UUID.randomUUID();
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'FA')", fa, org, le, "FTC" + tag);
        w1 = UUID.randomUUID();
        jdbc.update("insert into org.warehouse(id, factory_id, code, name) values (?, ?, 'W1', 'WH 1')", w1, fa);
        w2 = UUID.randomUUID();
        jdbc.update("insert into org.warehouse(id, factory_id, code, name) values (?, ?, 'W2', 'WH 2')", w2, fa);
        b1 = UUID.randomUUID();
        jdbc.update("insert into org.bin(id, warehouse_id, code) values (?, ?, 'B1')", b1, w1);
        b2 = UUID.randomUUID();
        jdbc.update("insert into org.bin(id, warehouse_id, code) values (?, ?, 'B2')", b2, w2);

        itemId = UUID.randomUUID();
        jdbc.update("insert into item.item(id, code, name, kind, base_uom, status) values (?, ?, 'Steel Sheet', 'RAW_MATERIAL', 'KG', 'ACTIVE')",
                itemId, "RM-STL-" + tag);

        tx.executeWithoutResult(st -> posting.post(new PostingCommand(
                fa, w1, b1, itemId, InventoryClass.RAW, MovementKind.RECEIPT,
                new BigDecimal("20"), "KG", null, null, "INIT", UUID.randomUUID(), "1", UUID.randomUUID(), null)));

        mgr1 = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fa);
        mgr2 = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fa);
        viewer = TestUsers.create(jdbc, "VIEWER", "FACTORY", fa);
    }

    @Test
    void transfersStockIdempotentlyAndExecutesFourEyesStockCount() throws Exception {
        // Viewer blocked from creating transfer
        mvc.perform(post("/api/v1/transfers").header("Authorization", viewer.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fromWarehouseId":"%s","toWarehouseId":"%s","lines":[{"itemId":"%s","fromBinId":"%s","toBinId":"%s","inventoryClass":"RAW","qty":5,"uom":"KG"}]}"""
                                .formatted(w1, w2, itemId, b1, b2)))
                .andExpect(status().isForbidden());

        String trfBody = mvc.perform(post("/api/v1/transfers").header("Authorization", mgr1.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fromWarehouseId":"%s","toWarehouseId":"%s","reason":"Move to W2","lines":[{"itemId":"%s","fromBinId":"%s","toBinId":"%s","inventoryClass":"RAW","qty":5,"uom":"KG"}]}"""
                                .formatted(w1, w2, itemId, b1, b2)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID transferId = UUID.fromString(new com.fasterxml.jackson.databind.ObjectMapper().readTree(trfBody).get("id").asText());

        UUID postKey = UUID.randomUUID();
        mvc.perform(post("/api/v1/transfers/{id}/post", transferId)
                        .header("Authorization", mgr1.bearer())
                        .header("Idempotency-Key", postKey.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("POSTED"));

        // Replay returns duplicate = true without double moving stock
        mvc.perform(post("/api/v1/transfers/{id}/post", transferId)
                        .header("Authorization", mgr1.bearer())
                        .header("Idempotency-Key", postKey.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.duplicate").value(true));

        // Create cycle count in W1 (system_qty = 15)
        String cntBody = mvc.perform(post("/api/v1/stock-counts").header("Authorization", mgr1.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"warehouseId":"%s","countType":"CYCLE","reason":"Weekly cycle check"}""".formatted(w1)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.lines[0].systemQty").value(15))
                .andReturn().getResponse().getContentAsString();
        UUID countId = UUID.fromString(new com.fasterxml.jackson.databind.ObjectMapper().readTree(cntBody).get("id").asText());

        mvc.perform(put("/api/v1/stock-counts/{id}/lines", countId).header("Authorization", mgr1.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"lines":[{"lineNo":1,"itemId":"%s","binId":"%s","inventoryClass":"RAW","countedQty":13,"note":"2 KG damaged"}]}"""
                                .formatted(itemId, b1)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lines[0].varianceQty").value(-2));

        mvc.perform(post("/api/v1/stock-counts/{id}/submit", countId).header("Authorization", mgr1.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUBMITTED"));

        // Same user cannot self-approve
        mvc.perform(post("/api/v1/stock-counts/{id}/approve", countId)
                        .header("Authorization", mgr1.bearer())
                        .header("Idempotency-Key", UUID.randomUUID().toString()))
                .andExpect(status().isBadRequest());

        // Second manager approves -> posts COUNT_ADJUST variance -2
        mvc.perform(post("/api/v1/stock-counts/{id}/approve", countId)
                        .header("Authorization", mgr2.bearer())
                        .header("Idempotency-Key", UUID.randomUUID().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("POSTED"));

        BigDecimal balW1 = jdbc.queryForObject(
                "select qty_on_hand from inv.stock_balance where warehouse_id = ? and item_id = ?",
                BigDecimal.class, w1, itemId);
        assertThat(balW1).isEqualByComparingTo("13");
    }
}
