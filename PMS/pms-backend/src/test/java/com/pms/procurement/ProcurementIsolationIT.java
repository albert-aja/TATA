package com.pms.procurement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
import org.springframework.test.web.servlet.ResultActions;

/** Two factories, each with a warehouse, a PO and a receipt: nobody reaches the other side. */
@AutoConfigureMockMvc
@Import(TestDecoderConfig.class)
class ProcurementIsolationIT extends PostgresIT {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    UUID fa, fb, wa1, wa2, wb, supplier, itemA, itemB, poA, poB, poLineA, poLineB, receiptA, receiptB;
    User mgrA, mgrB, viewerA, whOnlyA1, whOnlyA2, adminOrg;

    @BeforeEach
    void fixture() {
        String tag = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID org = UUID.randomUUID(), le = UUID.randomUUID();
        jdbc.update("insert into org.organization(id, code, name) values (?, ?, 'O')", org, "OI" + tag);
        jdbc.update("insert into org.legal_entity(id, organization_id, code, name) values (?, ?, ?, 'LE')", le, org, "LI" + tag);
        fa = factory(org, le, "IA" + tag);
        fb = factory(org, le, "IB" + tag);
        wa1 = warehouse(fa, "A1");
        wa2 = warehouse(fa, "A2");
        wb = warehouse(fb, "B1");
        supplier = UUID.randomUUID();
        jdbc.update("insert into proc.supplier(id, code, name) values (?, ?, 'S')", supplier, "SI" + tag);
        itemA = item(fa);
        itemB = item(fb);
        poA = po(fa);
        poB = po(fb);
        poLineA = poLine(poA, itemA);
        poLineB = poLine(poB, itemB);
        receiptA = receipt(fa, wa1, poA, poLineA, itemA);
        receiptB = receipt(fb, wb, poB, poLineB, itemB);
        mgrA = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fa);
        mgrB = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fb);
        viewerA = TestUsers.create(jdbc, "VIEWER", "FACTORY", fa);
        whOnlyA1 = TestUsers.create(jdbc, "FACTORY_MANAGER", "WAREHOUSE", wa1);
        whOnlyA2 = TestUsers.create(jdbc, "FACTORY_MANAGER", "WAREHOUSE", wa2);
        adminOrg = TestUsers.create(jdbc, "SUPER_ADMIN", "ORG", null);
    }

    private UUID factory(UUID org, UUID le, String code) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'F')", id, org, le, code);
        return id;
    }

    private UUID warehouse(UUID f, String code) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into org.warehouse(id, factory_id, code, name) values (?, ?, ?, 'W')", id, f, code);
        return id;
    }

    private UUID item(UUID f) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into item.item(id, code, name, kind, base_uom) values (?, ?, 'I', 'RAW_MATERIAL', 'KG')", id, "II" + id.toString().substring(0, 10).toUpperCase());
        jdbc.update("insert into item.item_factory(id, item_id, factory_id, active) values (?, ?, ?, true)", UUID.randomUUID(), id, f);
        return id;
    }

    private UUID po(UUID f) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into proc.purchase_order(id, no, factory_id, supplier_id, status, submitted_by) values (?, ?, ?, ?, 'SUBMITTED', ?)", id, "PO-" + id, f, supplier, UUID.randomUUID());
        return id;
    }

    private UUID poLine(UUID poId, UUID item) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into proc.purchase_order_line(id, po_id, line_no, item_id, qty, uom) values (?, ?, 1, ?, 10, 'KG')", id, poId, item);
        return id;
    }

    private UUID receipt(UUID f, UUID w, UUID poId, UUID poLine, UUID item) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into proc.goods_receipt(id, no, factory_id, warehouse_id, po_id, supplier_id) values (?, ?, ?, ?, ?, ?)", id, "GRN-" + id, f, w, poId, supplier);
        jdbc.update("insert into proc.goods_receipt_line(id, receipt_id, line_no, po_line_id, item_id, qty, uom) values (?, ?, 1, ?, ?, 1, 'KG')", UUID.randomUUID(), id, poLine, item);
        return id;
    }

    private ResultActions read(User u, String path) throws Exception { return mvc.perform(get(path).header("Authorization", u.bearer())); }
    private ResultActions act(User u, String path) throws Exception {
        var req = post(path).header("Authorization", u.bearer());
        return mvc.perform(path.endsWith("/post") ? req.header("Idempotency-Key", UUID.randomUUID()) : req);
    }

    private ResultActions createReceipt(User u, UUID warehouse, UUID poId, UUID poLine, UUID item) throws Exception {
        String body = "{\"warehouseId\":\"" + warehouse + "\"" + (poId == null ? ",\"supplierId\":\"" + supplier + "\"" : ",\"poId\":\"" + poId + "\"")
                + ",\"lines\":[{" + (poLine == null ? "" : "\"poLineId\":\"" + poLine + "\",") + "\"itemId\":\"" + item + "\",\"qty\":1,\"uom\":\"KG\"}]}";
        return mvc.perform(post("/api/v1/goods-receipts").header("Authorization", u.bearer()).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test void listsAreScoped() throws Exception {
        read(mgrA, "/api/v1/purchase-orders").andExpect(jsonPath("$[*].id", hasItem(poA.toString()))).andExpect(jsonPath("$[*].id", not(hasItem(poB.toString()))));
        read(mgrB, "/api/v1/purchase-orders").andExpect(jsonPath("$[*].id", hasItem(poB.toString()))).andExpect(jsonPath("$[*].id", not(hasItem(poA.toString()))));
        read(whOnlyA1, "/api/v1/purchase-orders").andExpect(jsonPath("$.length()").value(0));
        read(adminOrg, "/api/v1/purchase-orders").andExpect(jsonPath("$[*].id", hasItem(poA.toString()))).andExpect(jsonPath("$[*].id", hasItem(poB.toString())));
        read(mgrA, "/api/v1/goods-receipts").andExpect(jsonPath("$[*].id", hasItem(receiptA.toString()))).andExpect(jsonPath("$[*].id", not(hasItem(receiptB.toString()))));
        read(whOnlyA1, "/api/v1/goods-receipts").andExpect(jsonPath("$[*].id", hasItem(receiptA.toString())));
        read(whOnlyA2, "/api/v1/goods-receipts").andExpect(jsonPath("$.length()").value(0));
        read(mgrA, "/api/v1/goods-receipts?poId=" + poB).andExpect(jsonPath("$.length()").value(0));
        read(mgrA, "/api/v1/suppliers").andExpect(jsonPath("$[*].id", hasItem(supplier.toString()))); // suppliers are global masters
    }

    @Test void readsOfTheOtherSideAre404() throws Exception {
        read(mgrA, "/api/v1/purchase-orders/" + poB).andExpect(status().isNotFound());
        read(mgrB, "/api/v1/purchase-orders/" + poA).andExpect(status().isNotFound());
        read(whOnlyA1, "/api/v1/purchase-orders/" + poA).andExpect(status().isNotFound());
        read(mgrA, "/api/v1/goods-receipts/" + receiptB).andExpect(status().isNotFound());
        read(whOnlyA2, "/api/v1/goods-receipts/" + receiptA).andExpect(status().isNotFound());
        read(whOnlyA1, "/api/v1/goods-receipts/" + receiptA).andExpect(status().isOk());
    }

    @Test void writesFromAnotherScopeAre404AndNeverChangeAnything() throws Exception {
        for (String action : new String[] {"approve", "cancel", "submit", "close"}) {
            act(mgrB, "/api/v1/purchase-orders/" + poA + "/" + action).andExpect(status().isNotFound());
        }
        mvc.perform(post("/api/v1/purchase-orders/" + poA + "/reject").header("Authorization", mgrB.bearer()).contentType(MediaType.APPLICATION_JSON).content("{\"note\":\"x\"}")).andExpect(status().isNotFound());
        act(mgrB, "/api/v1/goods-receipts/" + receiptA + "/post").andExpect(status().isNotFound());
        act(mgrB, "/api/v1/goods-receipts/" + receiptA + "/cancel").andExpect(status().isNotFound());
        act(whOnlyA2, "/api/v1/goods-receipts/" + receiptA + "/post").andExpect(status().isNotFound());
        mvc.perform(put("/api/v1/goods-receipts/" + receiptA).header("Authorization", mgrB.bearer()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"warehouseId\":\"" + wa1 + "\",\"supplierId\":\"" + supplier + "\",\"lines\":[{\"itemId\":\"" + itemA + "\",\"qty\":1,\"uom\":\"KG\"}]}")).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("select status from proc.purchase_order where id = ?", String.class, poA)).isEqualTo("SUBMITTED");
        assertThat(jdbc.queryForObject("select status from proc.goods_receipt where id = ?", String.class, receiptA)).isEqualTo("DRAFT");
        assertThat(jdbc.queryForObject("select count(*) from inv.stock_ledger where source_doc_id = ?", Integer.class, receiptA)).isZero();
    }

    @Test void foreignIdsInBodiesAreRejected() throws Exception {
        createReceipt(mgrB, wa1, null, null, itemA).andExpect(status().isNotFound());                       // foreign warehouse
        createReceipt(mgrB, wb, poA, poLineA, itemA).andExpect(status().isUnprocessableEntity());            // foreign PO
        createReceipt(mgrA, wa1, poA, poLineB, itemA).andExpect(status().isUnprocessableEntity());           // foreign PO line
        createReceipt(mgrA, wa1, null, null, itemB).andExpect(status().isUnprocessableEntity());             // item not active in A
        mvc.perform(post("/api/v1/purchase-orders").header("Authorization", mgrB.bearer()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"factoryId\":\"" + fa + "\",\"supplierId\":\"" + supplier + "\",\"lines\":[{\"itemId\":\"" + itemA + "\",\"qty\":1,\"uom\":\"KG\"}]}")).andExpect(status().isNotFound());
    }

    @Test void permissionsDecideWhatAVisibleUserMayDo() throws Exception {
        createReceipt(viewerA, wa1, null, null, itemA).andExpect(status().isForbidden());
        act(viewerA, "/api/v1/goods-receipts/" + receiptA + "/post").andExpect(status().isForbidden());
        act(viewerA, "/api/v1/purchase-orders/" + poA + "/approve").andExpect(status().isForbidden());
        // a warehouse-only clerk may receive in their warehouse (even against a PO of the factory) but not in the next one
        jdbc.update("update proc.purchase_order set status = 'APPROVED' where id = ?", poA);
        createReceipt(whOnlyA1, wa1, poA, poLineA, itemA).andExpect(status().isCreated());
        createReceipt(whOnlyA1, wa2, null, null, itemA).andExpect(status().isNotFound());
        act(whOnlyA1, "/api/v1/purchase-orders/" + poA + "/approve").andExpect(status().isNotFound());
    }
}
