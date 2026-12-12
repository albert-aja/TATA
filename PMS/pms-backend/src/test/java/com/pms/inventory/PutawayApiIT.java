package com.pms.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.matchesPattern;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@AutoConfigureMockMvc
@Import(TestDecoderConfig.class)
class PutawayApiIT extends PostgresIT {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired InventoryPostingService posting;
    @Autowired PlatformTransactionManager txm;

    UUID fa, wa, wa2, binA, binB, binC, binX, plain, lotItem, serialItem, lot1, pallet;
    User mgr, other, viewer, mgrB, whOnlyA, whOnly2;

    @BeforeEach
    void fixture() throws Exception {
        String tag = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID org = UUID.randomUUID(), le = UUID.randomUUID(), fb = UUID.randomUUID();
        jdbc.update("insert into org.organization(id, code, name) values (?, ?, 'O')", org, "OP" + tag);
        jdbc.update("insert into org.legal_entity(id, organization_id, code, name) values (?, ?, ?, 'LE')", le, org, "LP" + tag);
        fa = UUID.randomUUID();
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'F')", fa, org, le, "PA" + tag);
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'F')", fb, org, le, "PB" + tag);
        wa = warehouse("W1");
        wa2 = warehouse("W2");
        binA = bin(wa, "A");
        binB = bin(wa, "B");
        binC = bin(wa, "C");
        binX = bin(wa2, "X");
        plain = item("KG", false, false);
        lotItem = item("KG", true, false);
        serialItem = item("PCS", false, true);
        lot1 = UUID.randomUUID();
        jdbc.update("insert into inv.lot(id, item_id, lot_no) values (?, ?, 'LOT-1')", lot1, lotItem);
        mgr = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fa);
        other = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fa);
        viewer = TestUsers.create(jdbc, "VIEWER", "FACTORY", fa);
        mgrB = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fb);
        whOnlyA = TestUsers.create(jdbc, "FACTORY_MANAGER", "WAREHOUSE", wa);
        whOnly2 = TestUsers.create(jdbc, "FACTORY_MANAGER", "WAREHOUSE", wa2);
        // stock in bin A, then a pallet carrying all of it
        stockIn(plain, null, "10", null);
        stockIn(lotItem, new LotSpec("LOT-1", null, null, null), "5", null);
        stockIn(serialItem, null, "2", List.of("S1", "S2"));
        pallet = UUID.randomUUID();
        jdbc.update("insert into inv.pallet(id, code, factory_id, warehouse_id, bin_id) values (?, ?, ?, ?, ?)", pallet, String.format("%018d", Math.abs(pallet.getMostSignificantBits() % 1_000_000_000_000_000_000L)), fa, wa, binA);
        mvc.perform(put("/api/v1/pallets/" + pallet + "/contents").header("Authorization", mgr.bearer()).contentType(MediaType.APPLICATION_JSON).content(
                "{\"lines\":[{\"itemId\":\"" + plain + "\",\"qty\":10},{\"itemId\":\"" + lotItem + "\",\"qty\":5,\"lotNo\":\"LOT-1\"},{\"itemId\":\"" + serialItem + "\",\"qty\":2,\"serials\":[\"S1\",\"S2\"]}]}"))
           .andExpect(status().isOk());
    }

    private UUID warehouse(String code) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into org.warehouse(id, factory_id, code, name) values (?, ?, ?, 'W')", id, fa, code);
        return id;
    }

    private UUID bin(UUID w, String code) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into org.bin(id, warehouse_id, code) values (?, ?, ?)", id, w, code);
        return id;
    }

    private UUID item(String uom, boolean lot, boolean serial) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into item.item(id, code, name, kind, base_uom, is_lot_tracked, is_serial_tracked) values (?, ?, 'PU item', 'RAW_MATERIAL', ?, ?, ?)", id, "U" + id.toString().substring(0, 10).toUpperCase(), uom, lot, serial);
        jdbc.update("insert into item.item_factory(id, item_id, factory_id, active) values (?, ?, ?, true)", UUID.randomUUID(), id, fa);
        return id;
    }

    private void stockIn(UUID item, LotSpec lot, String qty, List<String> serials) {
        new TransactionTemplate(txm).executeWithoutResult(s -> posting.post(new PostingCommand(fa, wa, binA, item, InventoryClass.RAW, MovementKind.ADJUST_IN, new BigDecimal(qty), null, lot, serials,
                "TEST", UUID.randomUUID(), "1", null, null)));
    }

    private ResultActions createRaw(User u, UUID palletId, UUID toBin, UUID key) throws Exception {
        var req = post("/api/v1/putaway-tasks").header("Authorization", u.bearer()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"palletId\":\"" + palletId + "\",\"toBinId\":\"" + toBin + "\"}");
        return mvc.perform(key == null ? req : req.header("Idempotency-Key", key));
    }

    private UUID create(User u, UUID palletId, UUID toBin) throws Exception {
        String json = createRaw(u, palletId, toBin, null).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(json.replaceAll(".*?\"id\":\"([0-9a-f-]{36})\".*", "$1"));
    }

    private ResultActions complete(User u, UUID task, UUID key) throws Exception {
        return mvc.perform(post("/api/v1/putaway-tasks/" + task + "/complete").header("Authorization", u.bearer()).header("Idempotency-Key", key));
    }

    private ResultActions act(User u, UUID task, String action) throws Exception {
        return mvc.perform(post("/api/v1/putaway-tasks/" + task + "/" + action).header("Authorization", u.bearer()));
    }

    private BigDecimal qtyAt(UUID item, UUID bin) {
        var r = jdbc.queryForList("select qty_on_hand from inv.stock_balance where item_id = ? and bin_id = ?", BigDecimal.class, item, bin);
        return r.isEmpty() ? BigDecimal.ZERO : r.get(0);
    }

    private int putawayLedger(UUID task) { return jdbc.queryForObject("select count(*) from inv.stock_ledger where source_doc_type = 'PUTAWAY' and source_doc_id = ?", Integer.class, task); }
    private String taskStatus(UUID id) { return jdbc.queryForObject("select status from inv.putaway_task where id = ?", String.class, id); }
    private UUID palletBin() { return jdbc.queryForObject("select bin_id from inv.pallet where id = ?", UUID.class, pallet); }

    // ------------------------------------------------------------ create / cancel
    @Test void createStartsAnOpenTaskWithNumberAndLocations() throws Exception {
        createRaw(mgr, pallet, binB, null).andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("OPEN")).andExpect(jsonPath("$.no", matchesPattern("PUT/.+/\\d{2}/\\d{4}/\\d{4}")))
            .andExpect(jsonPath("$.fromBinId").value(binA.toString())).andExpect(jsonPath("$.toBinId").value(binB.toString())).andExpect(jsonPath("$.duplicate").value(false));
    }

    @Test void creationRules() throws Exception {
        UUID empty = UUID.randomUUID();
        jdbc.update("insert into inv.pallet(id, code, factory_id, warehouse_id, bin_id) values (?, ?, ?, ?, ?)", empty, String.format("%018d", Math.abs(empty.getMostSignificantBits() % 1_000_000_000_000_000_000L)), fa, wa, binA);
        createRaw(mgr, empty, binB, null).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("empty")));
        createRaw(mgr, pallet, binX, null).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("warehouse")));
        createRaw(mgr, pallet, UUID.randomUUID(), null).andExpect(status().isUnprocessableEntity());
        createRaw(mgr, pallet, binA, null).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("already in that bin")));
        UUID t = create(mgr, pallet, binB);
        createRaw(mgr, pallet, binC, null).andExpect(status().isConflict());
        act(mgr, t, "cancel").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
        act(mgr, t, "cancel").andExpect(status().isConflict());
        create(mgr, pallet, binC);
    }

    @Test void scopeAndPermissions() throws Exception {
        createRaw(viewer, pallet, binB, null).andExpect(status().isForbidden());
        createRaw(mgrB, pallet, binB, null).andExpect(status().isNotFound());
        createRaw(whOnly2, pallet, binB, null).andExpect(status().isNotFound());
        UUID t = create(whOnlyA, pallet, binB);
        mvc.perform(get("/api/v1/putaway-tasks/" + t).header("Authorization", viewer.bearer())).andExpect(status().isOk());
        mvc.perform(get("/api/v1/putaway-tasks/" + t).header("Authorization", mgrB.bearer())).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/putaway-tasks").header("Authorization", mgrB.bearer())).andExpect(jsonPath("$[*].id", not(hasItem(t.toString()))));
        mvc.perform(get("/api/v1/putaway-tasks").param("palletId", pallet.toString()).header("Authorization", whOnlyA.bearer())).andExpect(jsonPath("$[*].id", hasItem(t.toString())));
        mvc.perform(get("/api/v1/putaway-tasks").header("Authorization", whOnly2.bearer())).andExpect(jsonPath("$[*].id", not(hasItem(t.toString()))));
        act(mgrB, t, "cancel").andExpect(status().isNotFound());
        act(viewer, t, "cancel").andExpect(status().isForbidden());
        complete(mgrB, t, UUID.randomUUID()).andExpect(status().isNotFound());
        complete(viewer, t, UUID.randomUUID()).andExpect(status().isForbidden());
        assertThat(taskStatus(t)).isEqualTo("OPEN");
    }

    @Test void idempotentCreateGivesOneTask() throws Exception {
        UUID key = UUID.randomUUID();
        createRaw(mgr, pallet, binB, key).andExpect(status().isCreated()).andExpect(jsonPath("$.duplicate").value(false));
        createRaw(mgr, pallet, binB, key).andExpect(status().isOk()).andExpect(jsonPath("$.duplicate").value(true));
        assertThat(jdbc.queryForObject("select count(*) from inv.putaway_task where command_id = ?", Integer.class, key)).isEqualTo(1);
        createRaw(other, pallet, binB, key).andExpect(status().isConflict());
        createRaw(mgr, pallet, binC, key).andExpect(status().isConflict());
    }

    // ------------------------------------------------------------ complete
    @Test void completingMovesEveryLineAndKeepsLotSerialsAndClassIntact() throws Exception {
        UUID t = create(mgr, pallet, binB);
        complete(mgr, t, UUID.randomUUID()).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DONE")).andExpect(jsonPath("$.duplicate").value(false))
            .andExpect(jsonPath("$.doneBy").value(mgr.profileId().toString()));
        for (UUID item : List.of(plain, lotItem, serialItem)) {
            assertThat(qtyAt(item, binA)).isEqualByComparingTo("0");
        }
        assertThat(qtyAt(plain, binB)).isEqualByComparingTo("10");
        assertThat(qtyAt(lotItem, binB)).isEqualByComparingTo("5");
        assertThat(qtyAt(serialItem, binB)).isEqualByComparingTo("2");
        assertThat(jdbc.queryForObject("select lot_id from inv.stock_balance where item_id = ? and bin_id = ?", UUID.class, lotItem, binB)).isEqualTo(lot1);
        assertThat(jdbc.queryForObject("select count(*) from inv.serial_unit where item_id = ? and status = 'IN_STOCK' and bin_id = ? and inventory_class = 'RAW'", Integer.class, serialItem, binB)).isEqualTo(2);
        assertThat(palletBin()).isEqualTo(binB);
        assertThat(putawayLedger(t)).isEqualTo(6);
        assertThat(jdbc.queryForObject("select count(*) from inv.pallet_movement where putaway_task_id = ? and from_bin_id = ? and to_bin_id = ?", Integer.class, t, binA, binB)).isEqualTo(1);
        mvc.perform(get("/api/v1/pallets/" + pallet).header("Authorization", mgr.bearer())).andExpect(jsonPath("$.binId").value(binB.toString())).andExpect(jsonPath("$.consistent").value(true));
        mvc.perform(get("/api/v1/stock/reconcile").param("factoryId", fa.toString()).header("Authorization", mgr.bearer())).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }

    @Test void theSameKeyTwiceGivesOneMovement() throws Exception {
        UUID t = create(mgr, pallet, binB);
        UUID key = UUID.randomUUID();
        complete(mgr, t, key).andExpect(status().isOk()).andExpect(jsonPath("$.duplicate").value(false));
        complete(mgr, t, key).andExpect(status().isOk()).andExpect(jsonPath("$.duplicate").value(true)).andExpect(jsonPath("$.status").value("DONE"));
        assertThat(putawayLedger(t)).isEqualTo(6);
        assertThat(qtyAt(plain, binB)).isEqualByComparingTo("10");
        complete(other, t, key).andExpect(status().isConflict());
        complete(mgr, t, UUID.randomUUID()).andExpect(status().isConflict());
        UUID back = create(mgr, pallet, binA);
        complete(mgr, back, key).andExpect(status().isConflict());
        assertThat(taskStatus(back)).isEqualTo("OPEN");
    }

    @Test void completingWithoutAKeyIsRejected() throws Exception {
        UUID t = create(mgr, pallet, binB);
        mvc.perform(post("/api/v1/putaway-tasks/" + t + "/complete").header("Authorization", mgr.bearer())).andExpect(status().isBadRequest()).andExpect(jsonPath("$.message", containsString("Idempotency-Key")));
        mvc.perform(post("/api/v1/putaway-tasks/" + t + "/complete").header("Authorization", mgr.bearer()).header("Idempotency-Key", "nope")).andExpect(status().isBadRequest());
        assertThat(taskStatus(t)).isEqualTo("OPEN");
        assertThat(putawayLedger(t)).isZero();
    }

    @Test void concurrentCompletesWithOneKeyMoveOnce() throws Exception {
        UUID t = create(mgr, pallet, binB);
        UUID key = UUID.randomUUID();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Callable<String> c = () -> { go.await(); return complete(mgr, t, key).andReturn().getResponse().getContentAsString(); };
            Future<String> a = pool.submit(c), b = pool.submit(c);
            go.countDown();
            assertThat(List.of(a.get().contains("\"duplicate\":true"), b.get().contains("\"duplicate\":true"))).containsExactlyInAnyOrder(true, false);
        } finally {
            pool.shutdownNow();
        }
        assertThat(putawayLedger(t)).isEqualTo(6);
    }

    @Test void insufficientStockFailsAtomically() throws Exception {
        UUID t = create(mgr, pallet, binB);
        jdbc.update("update inv.stock_balance set qty_on_hand = 3 where item_id = ? and bin_id = ?", plain, binA);
        complete(mgr, t, UUID.randomUUID()).andExpect(status().isConflict()).andExpect(jsonPath("$.message", containsString("no longer match the stock")));
        assertThat(taskStatus(t)).isEqualTo("OPEN");
        assertThat(palletBin()).isEqualTo(binA);
        assertThat(putawayLedger(t)).isZero();
        assertThat(qtyAt(lotItem, binB)).isEqualByComparingTo("0");
    }

    @Test void aFailureInALaterLineRollsBackTheEarlierOnes() throws Exception {
        UUID t = create(mgr, pallet, binB);
        // lines are posted in item-id order; break the last one so earlier lines have really been written when it fails
        UUID last = List.of(plain, lotItem, serialItem).stream().max(UUID::compareTo).orElseThrow();
        jdbc.update("update item.item_factory set active = false where item_id = ? and factory_id = ?", last, fa);   // fails inside the posting loop, after earlier lines were written
        complete(mgr, t, UUID.randomUUID()).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("Line")));
        assertThat(taskStatus(t)).isEqualTo("OPEN");
        assertThat(palletBin()).isEqualTo(binA);
        assertThat(putawayLedger(t)).isZero();
        for (UUID item : List.of(plain, lotItem, serialItem)) assertThat(qtyAt(item, binB)).isEqualByComparingTo("0");
    }

    @Test void aToBinOfAnotherFactoryOrWarehouseIsRefusedEvenForAWarehouseOnlyClerk() throws Exception {
        UUID fb2 = UUID.randomUUID(), wb2 = UUID.randomUUID(), binForeign = UUID.randomUUID();
        UUID org = jdbc.queryForObject("select organization_id from org.factory where id = ?", UUID.class, fa);
        UUID le = jdbc.queryForObject("select legal_entity_id from org.factory where id = ?", UUID.class, fa);
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'F')", fb2, org, le, "ZZ" + fb2.toString().substring(0, 8));
        jdbc.update("insert into org.warehouse(id, factory_id, code, name) values (?, ?, 'WZ', 'W')", wb2, fb2);
        jdbc.update("insert into org.bin(id, warehouse_id, code) values (?, ?, 'Z')", binForeign, wb2);
        createRaw(whOnlyA, pallet, binForeign, null).andExpect(status().isUnprocessableEntity());
        createRaw(whOnlyA, pallet, binX, null).andExpect(status().isUnprocessableEntity());
    }

    @Test void completeAndCancelRacingOnlyOneWins() throws Exception {
        UUID t = create(mgr, pallet, binB);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Callable<Integer> c = () -> { go.await(); return complete(mgr, t, UUID.randomUUID()).andReturn().getResponse().getStatus(); };
            Callable<Integer> x = () -> { go.await(); return act(mgr, t, "cancel").andReturn().getResponse().getStatus(); };
            Future<Integer> fc = pool.submit(c), fx = pool.submit(x);
            go.countDown();
            assertThat(List.of(fc.get(), fx.get())).containsExactlyInAnyOrder(200, 409);
        } finally {
            pool.shutdownNow();
        }
        if (taskStatus(t).equals("DONE")) assertThat(palletBin()).isEqualTo(binB);
        else assertThat(palletBin()).isEqualTo(binA);
    }

    @Test void aPalletThatMovedOnItsOwnInvalidatesTheTask() throws Exception {
        UUID t = create(mgr, pallet, binB);
        jdbc.update("update inv.pallet set bin_id = ? where id = ?", binC, pallet);
        complete(mgr, t, UUID.randomUUID()).andExpect(status().isConflict()).andExpect(jsonPath("$.message", containsString("no longer")));
        assertThat(putawayLedger(t)).isZero();
    }

    @Test void aWarehouseOnlyClerkCompletesAndRoundTripsStayReconciled() throws Exception {
        for (UUID target : List.of(binB, binC, binA, binC)) {
            UUID t = create(whOnlyA, pallet, target);
            complete(whOnlyA, t, UUID.randomUUID()).andExpect(status().isOk());
            assertThat(palletBin()).isEqualTo(target);
        }
        assertThat(qtyAt(plain, binC)).isEqualByComparingTo("10");
        assertThat(jdbc.queryForObject("select count(*) from inv.serial_unit where item_id = ? and status = 'IN_STOCK' and bin_id = ?", Integer.class, serialItem, binC)).isEqualTo(2);
        mvc.perform(get("/api/v1/stock/reconcile").param("factoryId", fa.toString()).header("Authorization", mgr.bearer())).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/v1/pallets/" + pallet).header("Authorization", mgr.bearer())).andExpect(jsonPath("$.consistent").value(true));
    }
}
