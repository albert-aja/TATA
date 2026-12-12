package com.pms.procurement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.matchesPattern;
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
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@AutoConfigureMockMvc
@Import(TestDecoderConfig.class)
class GoodsReceiptApiIT extends PostgresIT {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    UUID fa, wa, wa2, bin, supplier, inactiveSupplier, plain, ctnItem, lotItem, serialItem, shelfItem, po, poLinePlain, poLineCtn;
    User receiver, other, viewerA, mgrB, whOnly;

    @BeforeEach
    void fixture() {
        String tag = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID org = UUID.randomUUID(), le = UUID.randomUUID();
        jdbc.update("insert into org.organization(id, code, name) values (?, ?, 'O')", org, "OG" + tag);
        jdbc.update("insert into org.legal_entity(id, organization_id, code, name) values (?, ?, ?, 'LE')", le, org, "LG" + tag);
        fa = UUID.randomUUID();
        UUID fb = UUID.randomUUID();
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'F')", fa, org, le, "GA" + tag);
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'F')", fb, org, le, "GB" + tag);
        wa = UUID.randomUUID();
        wa2 = UUID.randomUUID();
        bin = UUID.randomUUID();
        jdbc.update("insert into org.warehouse(id, factory_id, code, name) values (?, ?, 'W1', 'W')", wa, fa);
        jdbc.update("insert into org.warehouse(id, factory_id, code, name) values (?, ?, 'W2', 'W')", wa2, fa);
        jdbc.update("insert into org.bin(id, warehouse_id, code) values (?, ?, 'B1')", bin, wa);
        supplier = supplier("S" + tag, true);
        inactiveSupplier = supplier("I" + tag, false);
        plain = item("KG", false, false, null);
        ctnItem = item("PCS", false, false, null);
        jdbc.update("insert into item.uom_conversion(id, item_id, from_uom, to_uom, factor) values (?, ?, 'CTN', 'PCS', 12)", UUID.randomUUID(), ctnItem);
        lotItem = item("KG", true, false, null);
        serialItem = item("PCS", false, true, null);
        shelfItem = item("KG", true, false, 30);
        receiver = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fa);
        other = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fa);
        viewerA = TestUsers.create(jdbc, "VIEWER", "FACTORY", fa);
        mgrB = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fb);
        whOnly = TestUsers.create(jdbc, "FACTORY_MANAGER", "WAREHOUSE", wa);
        po = approvedPo(supplier);
        poLinePlain = poLine(po, 1, plain, "10", "KG");
        poLineCtn = poLine(po, 2, ctnItem, "2", "CTN");
    }

    private UUID supplier(String code, boolean active) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into proc.supplier(id, code, name, active) values (?, ?, 'Sup', ?)", id, code, active);
        return id;
    }

    private UUID item(String uom, boolean lot, boolean serial, Integer shelfLife) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into item.item(id, code, name, kind, base_uom, is_lot_tracked, is_serial_tracked, shelf_life_days) values (?, ?, 'GR item', 'RAW_MATERIAL', ?, ?, ?, ?)",
                id, "G" + id.toString().substring(0, 10).toUpperCase(), uom, lot, serial, shelfLife);
        jdbc.update("insert into item.item_factory(id, item_id, factory_id, active) values (?, ?, ?, true)", UUID.randomUUID(), id, fa);
        return id;
    }

    private UUID approvedPo(UUID sup) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into proc.purchase_order(id, no, factory_id, supplier_id, status) values (?, ?, ?, ?, 'APPROVED')", id, "PO-" + id, fa, sup);
        return id;
    }

    private UUID poLine(UUID poId, int no, UUID item, String qty, String uom) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into proc.purchase_order_line(id, po_id, line_no, item_id, qty, uom) values (?, ?, ?, ?, ?::numeric, ?)", id, poId, no, item, qty, uom);
        return id;
    }

    private static String line(UUID poLine, UUID item, String qty, String uom, String extra) {
        return "{" + (poLine == null ? "" : "\"poLineId\":\"" + poLine + "\",") + "\"itemId\":\"" + item + "\",\"qty\":" + qty + ",\"uom\":\"" + uom + "\"" + (extra == null ? "" : "," + extra) + "}";
    }

    private String body(UUID warehouse, UUID poId, UUID supplierId, String... lines) {
        return "{\"warehouseId\":\"" + warehouse + "\"" + (poId == null ? "" : ",\"poId\":\"" + poId + "\"") + (supplierId == null ? "" : ",\"supplierId\":\"" + supplierId + "\"")
                + ",\"deliveryNoteNo\":\"DN-1\",\"lines\":[" + String.join(",", lines) + "]}";
    }

    private ResultActions createRaw(User u, String body) throws Exception {
        return mvc.perform(post("/api/v1/goods-receipts").header("Authorization", u.bearer()).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private UUID create(User u, String body) throws Exception {
        String json = createRaw(u, body).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(json.replaceAll(".*?\"id\":\"([0-9a-f-]{36})\".*", "$1"));
    }

    private ResultActions act(User u, UUID id, String action) throws Exception {
        return act(u, id, action, UUID.randomUUID());
    }

    private ResultActions act(User u, UUID id, String action, UUID key) throws Exception {
        var req = post("/api/v1/goods-receipts/" + id + "/" + action).header("Authorization", u.bearer());
        return mvc.perform(action.equals("post") ? req.header("Idempotency-Key", key) : req);
    }

    private BigDecimal stock(UUID item) {
        var rows = jdbc.queryForList("select sum(qty_on_hand) from inv.stock_balance where item_id = ?", BigDecimal.class, item);
        return rows.isEmpty() || rows.get(0) == null ? BigDecimal.ZERO : rows.get(0);
    }

    private BigDecimal receivedOf(UUID poLine) { return jdbc.queryForObject("select received_qty from proc.purchase_order_line where id = ?", BigDecimal.class, poLine); }
    private String poStatus(UUID id) { return jdbc.queryForObject("select status from proc.purchase_order where id = ?", String.class, id); }
    private String grStatus(UUID id) { return jdbc.queryForObject("select status from proc.goods_receipt where id = ?", String.class, id); }
    private int ledger(UUID doc) { return jdbc.queryForObject("select count(*) from inv.stock_ledger where source_doc_id = ?", Integer.class, doc); }

    @Test void receiptAgainstAPoPostsStockAndMovesThePoToPartialThenClosed() throws Exception {
        UUID id = create(receiver, body(wa, po, null, line(poLinePlain, plain, "4", "KG", "\"binId\":\"" + bin + "\"")));
        mvc.perform(get("/api/v1/goods-receipts/" + id).header("Authorization", viewerA.bearer())).andExpect(status().isOk())
           .andExpect(jsonPath("$.no", matchesPattern("GRN/.+/\\d{2}/\\d{4}/\\d{4}"))).andExpect(jsonPath("$.status").value("DRAFT")).andExpect(jsonPath("$.supplierId").value(supplier.toString()));
        act(receiver, id, "post").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("POSTED")).andExpect(jsonPath("$.postedBy").value(receiver.profileId().toString()));
        assertThat(stock(plain).compareTo(new BigDecimal("4"))).isZero();
        assertThat(receivedOf(poLinePlain).compareTo(new BigDecimal("4"))).isZero();
        assertThat(poStatus(po)).isEqualTo("PARTIAL");
        assertThat(jdbc.queryForObject("select count(*) from inv.stock_ledger where source_doc_id = ? and source_doc_type = 'GOODS_RECEIPT' and movement_kind = 'RECEIPT'", Integer.class, id)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select posted_at is not null from proc.goods_receipt where id = ?", Boolean.class, id)).isTrue();

        UUID rest = create(receiver, body(wa, po, null, line(poLinePlain, plain, "6", "KG", null), line(poLineCtn, ctnItem, "24", "PCS", null)));
        act(receiver, rest, "post").andExpect(status().isOk());
        assertThat(poStatus(po)).isEqualTo("CLOSED");
        assertThat(receivedOf(poLineCtn).compareTo(new BigDecimal("2"))).isZero();
        assertThat(stock(ctnItem).compareTo(new BigDecimal("24"))).isZero();
        createRaw(receiver, body(wa, po, null, line(poLinePlain, plain, "1", "KG", null))).andExpect(status().isUnprocessableEntity()); // closed PO
    }

    @Test void overReceiptIsRejectedAtSaveAndAtPostAndUnitsAreConverted() throws Exception {
        createRaw(receiver, body(wa, po, null, line(poLinePlain, plain, "10.0001", "KG", null))).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("exceeds the open quantity")));
        createRaw(receiver, body(wa, po, null, line(poLineCtn, ctnItem, "25", "PCS", null))).andExpect(status().isUnprocessableEntity());
        createRaw(receiver, body(wa, po, null, line(poLineCtn, ctnItem, "24", "PCS", null))).andExpect(status().isCreated());
        // two lines on the same PO line add up
        createRaw(receiver, body(wa, po, null, line(poLinePlain, plain, "6", "KG", null), line(poLinePlain, plain, "5", "KG", null))).andExpect(status().isUnprocessableEntity());
        // draft saved while open, then someone else receives first: the post re-checks under the lock
        UUID a = create(receiver, body(wa, po, null, line(poLinePlain, plain, "7", "KG", null)));
        UUID b = create(other, body(wa, po, null, line(poLinePlain, plain, "7", "KG", null)));
        act(receiver, a, "post").andExpect(status().isOk());
        act(other, b, "post").andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("exceeds the open quantity")));
        assertThat(grStatus(b)).isEqualTo("DRAFT");
        assertThat(stock(plain).compareTo(new BigDecimal("7"))).isZero();
    }

    @Test void unitRoundingNeverBlocksCompletionOfAPoLine() throws Exception {
        UUID p2 = approvedPo(supplier);
        UUID l2 = poLine(p2, 1, ctnItem, "1", "CTN");
        for (int i = 0; i < 3; i++) {
            UUID id = create(receiver, body(wa, p2, null, line(l2, ctnItem, "4", "PCS", null)));
            act(receiver, id, "post").andExpect(status().isOk());
        }
        assertThat(poStatus(p2)).isEqualTo("CLOSED");
        assertThat(jdbc.queryForObject("select received_base from proc.purchase_order_line where id = ?", BigDecimal.class, l2)).isEqualByComparingTo("12");
        assertThat(receivedOf(l2)).isEqualByComparingTo("1");
        createRaw(receiver, body(wa, p2, null, line(l2, ctnItem, "1", "PCS", null))).andExpect(status().isUnprocessableEntity());
    }

    @Test void aWarehouseOnlyClerkCanReceiveAndPostAgainstAPoOfTheirFactory() throws Exception {
        UUID id = create(whOnly, body(wa, po, null, line(poLinePlain, plain, "4", "KG", null)));
        act(whOnly, id, "post").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("POSTED"));
        assertThat(stock(plain)).isEqualByComparingTo("4");
        assertThat(receivedOf(poLinePlain)).isEqualByComparingTo("4");
        assertThat(poStatus(po)).isEqualTo("PARTIAL");
    }

    @Test void theOpenLinesOfAPoCanBeReadForReceivingByReceiversOnly() throws Exception {
        UUID p2 = approvedPo(supplier);
        UUID l2 = poLine(p2, 1, ctnItem, "1", "CTN");
        UUID id = create(receiver, body(wa, p2, null, line(l2, ctnItem, "7", "PCS", null)));
        act(receiver, id, "post").andExpect(status().isOk());
        for (User u : List.of(whOnly, receiver)) {
            mvc.perform(get("/api/v1/goods-receipts/po-lines").param("poId", p2.toString()).header("Authorization", u.bearer())).andExpect(status().isOk())
               .andExpect(jsonPath("$.status").value("PARTIAL")).andExpect(jsonPath("$.lines[0].baseUom").value("PCS"))
               .andExpect(jsonPath("$.lines[0].openBase").value(5)).andExpect(jsonPath("$.lines[0].uom").value("CTN")).andExpect(jsonPath("$.supplierId").value(supplier.toString()));
        }
        mvc.perform(get("/api/v1/goods-receipts/po-lines").param("poId", p2.toString()).header("Authorization", viewerA.bearer())).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/goods-receipts/po-lines").param("poId", p2.toString()).header("Authorization", mgrB.bearer())).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/goods-receipts/po-lines").param("poId", UUID.randomUUID().toString()).header("Authorization", receiver.bearer())).andExpect(status().isNotFound());
        // the remaining 5 PCS (not a rounded 0.4167 CTN) are accepted and close the order
        UUID rest = create(receiver, body(wa, p2, null, line(l2, ctnItem, "5", "PCS", null)));
        act(receiver, rest, "post").andExpect(status().isOk());
        assertThat(poStatus(p2)).isEqualTo("CLOSED");
    }

    @Test void receiptsAgainstAPoNeedAnActiveSupplier() throws Exception {
        UUID id = create(receiver, body(wa, po, null, line(poLinePlain, plain, "2", "KG", null)));
        jdbc.update("update proc.supplier set active = false where id = ?", supplier);
        createRaw(receiver, body(wa, po, null, line(poLinePlain, plain, "2", "KG", null))).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("inactive")));
        act(receiver, id, "post").andExpect(status().isUnprocessableEntity());
        assertThat(ledger(id)).isZero();
    }

    @Test void conflictingLinesOfOneReceiptAreRefusedWhenSaved() throws Exception {
        createRaw(receiver, body(wa, null, supplier, line(null, serialItem, "1", "PCS", "\"serials\":[\"D1\"]"), line(null, serialItem, "1", "PCS", "\"serials\":[\"D1\"]")))
            .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("more than once")));
        createRaw(receiver, body(wa, null, supplier, line(null, lotItem, "1", "KG", "\"lotNo\":\"X1\",\"expiresAt\":\"2027-01-01T00:00:00Z\""),
                line(null, lotItem, "1", "KG", "\"lotNo\":\"X1\",\"expiresAt\":\"2027-02-01T00:00:00Z\""))).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("different dates")));
        UUID seeded = create(receiver, body(wa, null, supplier, line(null, serialItem, "1", "PCS", "\"serials\":[\"E1\"]")));
        act(receiver, seeded, "post").andExpect(status().isOk());
        createRaw(receiver, body(wa, null, supplier, line(null, serialItem, "1", "PCS", "\"serials\":[\"E1\"]"))).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("already exists")));
        createRaw(receiver, body(wa, null, supplier, line(null, serialItem, "1", "PCS", "\"serials\":[null]"))).andExpect(status().isUnprocessableEntity());
        createRaw(receiver, body(wa, po, null, line(poLinePlain, plain, "0.00001", "KG", null))).andExpect(status().isBadRequest());
    }

    @Test void aFailureInsideThePostLoopRollsBackTheEarlierLines() throws Exception {
        UUID id = create(receiver, body(wa, null, supplier, line(null, lotItem, "3", "KG", "\"lotNo\":\"ROLL1\""), line(null, serialItem, "1", "PCS", "\"serials\":[\"R1\"]")));
        jdbc.update("insert into inv.serial_unit(id, item_id, serial_no, status, factory_id, inventory_class) values (?, ?, 'R1', 'IN_STOCK', ?, 'RAW')", UUID.randomUUID(), serialItem, fa);
        act(receiver, id, "post").andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("Line 2")));
        assertThat(grStatus(id)).isEqualTo("DRAFT");
        assertThat(ledger(id)).isZero();
        assertThat(stock(lotItem)).isEqualByComparingTo("0");
        assertThat(jdbc.queryForObject("select count(*) from inv.lot where item_id = ? and lot_no = 'ROLL1'", Integer.class, lotItem)).isZero();
    }

    @Test void replayingAPostKeyIsOnlyHonouredForTheSamePerson() throws Exception {
        UUID id = create(receiver, body(wa, po, null, line(poLinePlain, plain, "4", "KG", null)));
        UUID key = UUID.randomUUID();
        act(receiver, id, "post", key).andExpect(status().isOk());
        act(other, id, "post", key).andExpect(status().isConflict());
    }

    @Test void aLaterLineFailingLeavesNothingBehind() throws Exception {
        UUID id = create(receiver, body(wa, po, null, line(poLinePlain, plain, "3", "KG", null), line(poLineCtn, ctnItem, "12", "PCS", null)));
        jdbc.update("update item.item_factory set active = false where item_id = ?", ctnItem);
        act(receiver, id, "post").andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("Line 2")));
        assertThat(grStatus(id)).isEqualTo("DRAFT");
        assertThat(ledger(id)).isZero();
        assertThat(stock(plain)).isEqualByComparingTo("0");
        assertThat(receivedOf(poLinePlain)).isEqualByComparingTo("0");
        assertThat(poStatus(po)).isEqualTo("APPROVED");
    }

    @Test void creatingWithTheSameIdempotencyKeyTwiceGivesOneReceipt() throws Exception {
        UUID key = UUID.randomUUID();
        String body = body(wa, po, null, line(poLinePlain, plain, "4", "KG", null));
        String first = mvc.perform(post("/api/v1/goods-receipts").header("Authorization", receiver.bearer()).header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.duplicate").value(false)).andReturn().getResponse().getContentAsString();
        mvc.perform(post("/api/v1/goods-receipts").header("Authorization", receiver.bearer()).header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(body))
           .andExpect(status().isOk()).andExpect(jsonPath("$.duplicate").value(true)).andExpect(jsonPath("$.no").value(org.hamcrest.Matchers.containsString("GRN/")));
        assertThat(jdbc.queryForObject("select count(*) from proc.goods_receipt where command_id = ?", Integer.class, key)).isEqualTo(1);
        assertThat(first).contains("\"no\"");
        // another person, or another warehouse, with the same key is refused rather than treated as a repeat
        mvc.perform(post("/api/v1/goods-receipts").header("Authorization", other.bearer()).header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isConflict());
        mvc.perform(post("/api/v1/goods-receipts").header("Authorization", receiver.bearer()).header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON)
                .content(body(wa2, po, null, line(poLinePlain, plain, "4", "KG", null)))).andExpect(status().isConflict());
        // no key on a draft is fine (web)
        createRaw(receiver, body).andExpect(status().isCreated());
    }

    @Test void postingWithTheSameIdempotencyKeyTwiceGivesOnePosting() throws Exception {
        UUID id = create(receiver, body(wa, po, null, line(poLinePlain, plain, "4", "KG", null)));
        UUID key = UUID.randomUUID();
        act(receiver, id, "post", key).andExpect(status().isOk()).andExpect(jsonPath("$.duplicate").value(false)).andExpect(jsonPath("$.status").value("POSTED"));
        act(receiver, id, "post", key).andExpect(status().isOk()).andExpect(jsonPath("$.duplicate").value(true)).andExpect(jsonPath("$.status").value("POSTED"));
        assertThat(ledger(id)).isEqualTo(1);
        assertThat(stock(plain)).isEqualByComparingTo("4");
        assertThat(receivedOf(poLinePlain)).isEqualByComparingTo("4");
        act(receiver, id, "post", UUID.randomUUID()).andExpect(status().isConflict());           // a new key on a posted receipt is a real second post
        UUID second = create(receiver, body(wa, po, null, line(poLinePlain, plain, "1", "KG", null)));
        act(receiver, second, "post", key).andExpect(status().isConflict());                       // the key belongs to the first receipt
        assertThat(grStatus(second)).isEqualTo("DRAFT");
    }

    @Test void postingWithoutAnIdempotencyKeyIsRejected() throws Exception {
        UUID id = create(receiver, body(wa, po, null, line(poLinePlain, plain, "4", "KG", null)));
        mvc.perform(post("/api/v1/goods-receipts/" + id + "/post").header("Authorization", receiver.bearer())).andExpect(status().isBadRequest())
           .andExpect(jsonPath("$.message", containsString("Idempotency-Key")));
        mvc.perform(post("/api/v1/goods-receipts/" + id + "/post").header("Authorization", receiver.bearer()).header("Idempotency-Key", "not-a-uuid")).andExpect(status().isBadRequest());
        assertThat(grStatus(id)).isEqualTo("DRAFT");
        assertThat(ledger(id)).isZero();
    }

    @Test void concurrentPostsWithTheSameKeyPostOnce() throws Exception {
        UUID id = create(receiver, body(wa, po, null, line(poLinePlain, plain, "4", "KG", null)));
        UUID key = UUID.randomUUID();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Callable<String> c = () -> { go.await(); return act(receiver, id, "post", key).andReturn().getResponse().getContentAsString(); };
            Future<String> a = pool.submit(c), b = pool.submit(c);
            go.countDown();
            String ra = a.get(), rb = b.get();
            assertThat(java.util.List.of(ra.contains("\"duplicate\":true"), rb.contains("\"duplicate\":true"))).containsExactlyInAnyOrder(true, false);
        } finally {
            pool.shutdownNow();
        }
        assertThat(ledger(id)).isEqualTo(1);
        assertThat(stock(plain)).isEqualByComparingTo("4");
    }

    @Test void postingTwiceIsAConflictAndChangesNothing() throws Exception {
        UUID id = create(receiver, body(wa, po, null, line(poLinePlain, plain, "4", "KG", null)));
        act(receiver, id, "post").andExpect(status().isOk());
        act(receiver, id, "post").andExpect(status().isConflict());
        assertThat(stock(plain)).isEqualByComparingTo("4");
        assertThat(receivedOf(poLinePlain)).isEqualByComparingTo("4");
        assertThat(ledger(id)).isEqualTo(1);
    }

    @Test void poRulesAreEnforced() throws Exception {
        UUID otherPo = approvedPo(supplier);
        UUID otherLine = poLine(otherPo, 1, plain, "5", "KG");
        createRaw(receiver, body(wa, po, null, line(otherLine, plain, "1", "KG", null))).andExpect(status().isUnprocessableEntity());
        createRaw(receiver, body(wa, po, null, line(poLinePlain, lotItem, "1", "KG", "\"lotNo\":\"L1\""))).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("does not match")));
        createRaw(receiver, body(wa, po, null, line(null, plain, "1", "KG", null))).andExpect(status().isUnprocessableEntity());
        createRaw(receiver, body(wa, null, supplier, line(poLinePlain, plain, "1", "KG", null))).andExpect(status().isUnprocessableEntity());
        createRaw(receiver, body(wa, po, UUID.randomUUID(), line(poLinePlain, plain, "1", "KG", null))).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("supplier")));
        for (String st : List.of("DRAFT", "SUBMITTED", "CANCELLED", "CLOSED", "REJECTED")) {
            jdbc.update("update proc.purchase_order set status = ? where id = ?", st, otherPo);
            createRaw(receiver, body(wa, otherPo, null, line(otherLine, plain, "1", "KG", null))).andExpect(status().isUnprocessableEntity());
        }
        createRaw(receiver, body(wa, UUID.randomUUID(), null, line(poLinePlain, plain, "1", "KG", null))).andExpect(status().isUnprocessableEntity());
        jdbc.update("update proc.purchase_order set status = 'PARTIAL' where id = ?", otherPo);
        createRaw(receiver, body(wa, otherPo, null, line(otherLine, plain, "1", "KG", null))).andExpect(status().isCreated());
    }

    @Test void aPoCancelledAfterSavingBlocksThePost() throws Exception {
        UUID id = create(receiver, body(wa, po, null, line(poLinePlain, plain, "4", "KG", null)));
        jdbc.update("update proc.purchase_order set status = 'CANCELLED' where id = ?", po);
        act(receiver, id, "post").andExpect(status().isUnprocessableEntity());
        assertThat(ledger(id)).isZero();
    }

    @Test void receiptWithoutAPoNeedsAnActiveSupplier() throws Exception {
        createRaw(receiver, body(wa, null, null, line(null, plain, "5", "KG", null))).andExpect(status().isUnprocessableEntity());
        createRaw(receiver, body(wa, null, inactiveSupplier, line(null, plain, "5", "KG", null))).andExpect(status().isUnprocessableEntity());
        UUID id = create(receiver, body(wa, null, supplier, line(null, plain, "5", "KG", null)));
        act(receiver, id, "post").andExpect(status().isOk());
        assertThat(stock(plain)).isEqualByComparingTo("5");
    }

    @Test void trackedItemsNeedLotsSerialsAndExpiry() throws Exception {
        createRaw(receiver, body(wa, null, supplier, line(null, lotItem, "5", "KG", null))).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("lot")));
        createRaw(receiver, body(wa, null, supplier, line(null, serialItem, "2", "PCS", "\"serials\":[\"A\"]"))).andExpect(status().isUnprocessableEntity());
        createRaw(receiver, body(wa, null, supplier, line(null, shelfItem, "5", "KG", "\"lotNo\":\"L9\""))).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("shelf life")));
        createRaw(receiver, body(wa, null, supplier, line(null, lotItem, "5", "KG", "\"lotNo\":\"" + "L".repeat(61) + "\""))).andExpect(status().isBadRequest());
        UUID id = create(receiver, body(wa, null, supplier, line(null, lotItem, "5", "KG", "\"lotNo\":\"L1\""), line(null, serialItem, "2", "PCS", "\"serials\":[\"S1\",\"S2\"]"),
                line(null, shelfItem, "3", "KG", "\"lotNo\":\"L2\",\"manufacturedAt\":\"2026-01-01T00:00:00Z\"")));
        act(receiver, id, "post").andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select count(*) from inv.serial_unit where item_id = ? and status = 'IN_STOCK'", Integer.class, serialItem)).isEqualTo(2);
        assertThat(jdbc.queryForObject("select expires_at::date::text from inv.lot where item_id = ? and lot_no = 'L2'", String.class, shelfItem)).isEqualTo("2026-01-31");
        assertThat(stock(lotItem)).isEqualByComparingTo("5");
        // the same serial cannot be received twice
        createRaw(receiver, body(wa, null, supplier, line(null, serialItem, "1", "PCS", "\"serials\":[\"S1\"]"))).andExpect(status().isUnprocessableEntity()); // refused when saved
    }

    @Test void onlyTheCreatorEditsAndCancelsAndOnlyDrafts() throws Exception {
        UUID id = create(receiver, body(wa, po, null, line(poLinePlain, plain, "4", "KG", null)));
        String edit = body(wa, po, null, line(poLinePlain, plain, "2", "KG", null));
        mvc.perform(put("/api/v1/goods-receipts/" + id).header("Authorization", other.bearer()).contentType(MediaType.APPLICATION_JSON).content(edit)).andExpect(status().isForbidden());
        act(other, id, "cancel").andExpect(status().isForbidden());
        mvc.perform(put("/api/v1/goods-receipts/" + id).header("Authorization", receiver.bearer()).contentType(MediaType.APPLICATION_JSON).content(edit)).andExpect(status().isOk()).andExpect(jsonPath("$.lines[0].qty").value(2));
        mvc.perform(put("/api/v1/goods-receipts/" + id).header("Authorization", receiver.bearer()).contentType(MediaType.APPLICATION_JSON)
                .content(body(wa2, po, null, line(poLinePlain, plain, "2", "KG", null)))).andExpect(status().isUnprocessableEntity());
        act(receiver, id, "cancel").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
        act(receiver, id, "post").andExpect(status().isConflict());
        mvc.perform(put("/api/v1/goods-receipts/" + id).header("Authorization", receiver.bearer()).contentType(MediaType.APPLICATION_JSON).content(edit)).andExpect(status().isConflict());
        UUID posted = create(receiver, body(wa, po, null, line(poLinePlain, plain, "1", "KG", null)));
        act(receiver, posted, "post").andExpect(status().isOk());
        act(receiver, posted, "cancel").andExpect(status().isConflict());
    }

    @Test void scopeAndPermissions() throws Exception {
        createRaw(viewerA, body(wa, po, null, line(poLinePlain, plain, "1", "KG", null))).andExpect(status().isForbidden());
        createRaw(mgrB, body(wa, po, null, line(poLinePlain, plain, "1", "KG", null))).andExpect(status().isNotFound());
        UUID id = create(receiver, body(wa, po, null, line(poLinePlain, plain, "1", "KG", null)));
        act(mgrB, id, "post").andExpect(status().isNotFound());
        act(viewerA, id, "post").andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/goods-receipts/" + id).header("Authorization", mgrB.bearer())).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/goods-receipts").param("poId", po.toString()).header("Authorization", whOnly.bearer())).andExpect(jsonPath("$[*].id", hasItem(id.toString())));
        mvc.perform(get("/api/v1/goods-receipts").header("Authorization", mgrB.bearer())).andExpect(jsonPath("$.length()").value(0));
        createRaw(receiver, body(wa, po, null, line(poLinePlain, plain, "1", "KG", "\"binId\":\"" + UUID.randomUUID() + "\""))).andExpect(status().isUnprocessableEntity());
    }

    @Test void twoReceiptsRacingForTheLastQuantityOnlyOneWins() throws Exception {
        UUID a = create(receiver, body(wa, po, null, line(poLinePlain, plain, "10", "KG", null)));
        UUID b = create(other, body(wa, po, null, line(poLinePlain, plain, "10", "KG", null)));
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Callable<Integer> ca = () -> { go.await(); return act(receiver, a, "post").andReturn().getResponse().getStatus(); };
            Callable<Integer> cb = () -> { go.await(); return act(other, b, "post").andReturn().getResponse().getStatus(); };
            Future<Integer> fa1 = pool.submit(ca), fb1 = pool.submit(cb);
            go.countDown();
            assertThat(List.of(fa1.get(), fb1.get())).containsExactlyInAnyOrder(200, 422);
        } finally {
            pool.shutdownNow();
        }
        assertThat(stock(plain)).isEqualByComparingTo("10");
        assertThat(receivedOf(poLinePlain)).isEqualByComparingTo("10");
        assertThat(poStatus(po)).isEqualTo("PARTIAL");
    }
}
