package com.pms.procurement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.pms.support.PostgresIT;
import com.pms.support.TestDecoderConfig;
import com.pms.support.TestUsers;
import com.pms.support.TestUsers.User;
import java.math.BigDecimal;
import java.util.Random;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

/** After any sequence of receipts the ledger ties to the balances and to the purchase order's received quantities. */
@AutoConfigureMockMvc
@Import(TestDecoderConfig.class)
class ReceiptReconciliationIT extends PostgresIT {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @Test void ledgerBalancesAndPoProgressAgreeAfterManyReceipts() throws Exception {
        String tag = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID org = UUID.randomUUID(), le = UUID.randomUUID(), f = UUID.randomUUID(), w = UUID.randomUUID(), supplier = UUID.randomUUID(), po = UUID.randomUUID();
        jdbc.update("insert into org.organization(id, code, name) values (?, ?, 'O')", org, "OR" + tag);
        jdbc.update("insert into org.legal_entity(id, organization_id, code, name) values (?, ?, ?, 'LE')", le, org, "LR" + tag);
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'F')", f, org, le, "RF" + tag);
        jdbc.update("insert into org.warehouse(id, factory_id, code, name) values (?, ?, 'W', 'W')", w, f);
        jdbc.update("insert into proc.supplier(id, code, name) values (?, ?, 'S')", supplier, "SR" + tag);
        UUID item = UUID.randomUUID();
        jdbc.update("insert into item.item(id, code, name, kind, base_uom) values (?, ?, 'I', 'RAW_MATERIAL', 'PCS')", item, "IR" + tag);
        jdbc.update("insert into item.item_factory(id, item_id, factory_id, active) values (?, ?, ?, true)", UUID.randomUUID(), item, f);
        jdbc.update("insert into item.uom_conversion(id, item_id, from_uom, to_uom, factor) values (?, ?, 'CTN', 'PCS', 12)", UUID.randomUUID(), item);
        jdbc.update("insert into proc.purchase_order(id, no, factory_id, supplier_id, status) values (?, ?, ?, ?, 'APPROVED')", po, "PO-" + po, f, supplier);
        UUID poLine = UUID.randomUUID();
        jdbc.update("insert into proc.purchase_order_line(id, po_id, line_no, item_id, qty, uom) values (?, ?, 1, ?, 100, 'CTN')", poLine, po, item);
        User receiver = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", f);
        User admin = TestUsers.create(jdbc, "SUPER_ADMIN", "ORG", null);

        Random rnd = new Random(42);
        int pcs = 0;
        for (int i = 0; i < 12; i++) {
            boolean cartons = rnd.nextBoolean();
            int qty = 1 + rnd.nextInt(30);
            String uom = cartons ? "CTN" : "PCS";
            String body = "{\"warehouseId\":\"" + w + "\",\"poId\":\"" + po + "\",\"lines\":[{\"poLineId\":\"" + poLine + "\",\"itemId\":\"" + item + "\",\"qty\":" + qty + ",\"uom\":\"" + uom + "\"}]}";
            String json = mvc.perform(post("/api/v1/goods-receipts").header("Authorization", receiver.bearer()).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andReturn().getResponse().getContentAsString();
            if (!json.contains("\"id\"")) continue; // would exceed the open quantity: rejected at save, nothing to post
            UUID id = UUID.fromString(json.replaceAll(".*?\"id\":\"([0-9a-f-]{36})\".*", "$1"));
            int code = mvc.perform(post("/api/v1/goods-receipts/" + id + "/post").header("Authorization", receiver.bearer()).header("Idempotency-Key", UUID.randomUUID())).andReturn().getResponse().getStatus();
            if (code == 200) pcs += cartons ? qty * 12 : qty;
        }
        assertThat(pcs).isGreaterThan(0);
        BigDecimal onHand = jdbc.queryForObject("select coalesce(sum(qty_on_hand), 0) from inv.stock_balance where item_id = ?", BigDecimal.class, item);
        assertThat(onHand).isEqualByComparingTo(String.valueOf(pcs));
        BigDecimal ledger = jdbc.queryForObject("select coalesce(sum(qty_delta_base), 0) from inv.stock_ledger where item_id = ?", BigDecimal.class, item);
        assertThat(ledger).isEqualByComparingTo(onHand);
        assertThat(jdbc.queryForObject("select received_base from proc.purchase_order_line where id = ?", BigDecimal.class, poLine)).isEqualByComparingTo(onHand);
        mvc.perform(get("/api/v1/stock/reconcile").param("factoryId", f.toString()).header("Authorization", admin.bearer())).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }
}
