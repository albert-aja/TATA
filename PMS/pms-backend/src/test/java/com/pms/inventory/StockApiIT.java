package com.pms.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@AutoConfigureMockMvc
@Import(TestDecoderConfig.class)
class StockApiIT extends PostgresIT {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired InventoryPostingService posting;
    @Autowired PlatformTransactionManager txm;

    UUID fa, fb, wa1, wa2, wb1, plain, lotItem, serialItem;
    User adminOrg, viewerA, whViewerA1, viewerB, noInv;
    TransactionTemplate tx;

    @BeforeEach
    void fixture() {
        tx = new TransactionTemplate(txm);
        String tag = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID org = UUID.randomUUID(), le = UUID.randomUUID();
        jdbc.update("insert into org.organization(id, code, name) values (?, ?, 'O')", org, "OS" + tag);
        jdbc.update("insert into org.legal_entity(id, organization_id, code, name) values (?, ?, ?, 'LE')", le, org, "LS" + tag);
        fa = factory(org, le, "FA" + tag);
        fb = factory(org, le, "FB" + tag);
        wa1 = warehouse(fa, "A1");
        wa2 = warehouse(fa, "A2");
        wb1 = warehouse(fb, "B1");
        plain = item(false, false);
        lotItem = item(true, false);
        serialItem = item(false, true);
        adminOrg = TestUsers.create(jdbc, "VIEWER", "ORG", null);
        viewerA = TestUsers.create(jdbc, "VIEWER", "FACTORY", fa);
        whViewerA1 = TestUsers.create(jdbc, "VIEWER", "WAREHOUSE", wa1);
        viewerB = TestUsers.create(jdbc, "VIEWER", "FACTORY", fb);
        UUID role = UUID.randomUUID();
        jdbc.update("insert into iam.role(id, code, name) values (?, ?, 'No inventory')", role, "NOINV" + tag);
        jdbc.update("insert into iam.role_permission(role_id, permission_code) values (?, 'ORG_VIEW')", role);
        noInv = TestUsers.create(jdbc, "NOINV" + tag, "ORG", null);
    }

    private UUID factory(UUID org, UUID le, String code) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'F')", id, org, le, code);
        return id;
    }

    private UUID warehouse(UUID factory, String code) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into org.warehouse(id, factory_id, code, name) values (?, ?, ?, 'W')", id, factory, code);
        return id;
    }

    private UUID item(boolean lot, boolean serial) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into item.item(id, code, name, kind, base_uom, is_lot_tracked, is_serial_tracked) values (?, ?, 'Stock item', 'FINISHED_GOOD', 'PCS', ?, ?)",
                id, "S" + id.toString().substring(0, 10).toUpperCase(), lot, serial);
        jdbc.update("insert into item.item_factory(id, item_id, factory_id, active) values (?, ?, ?, true)", UUID.randomUUID(), id, fa);
        jdbc.update("insert into item.item_factory(id, item_id, factory_id, active) values (?, ?, ?, true)", UUID.randomUUID(), id, fb);
        return id;
    }

    private PostingResult post(UUID factory, UUID wh, UUID item, String qty, LotSpec lot, List<String> serials) {
        BigDecimal q = new BigDecimal(qty);
        PostingCommand c = new PostingCommand(factory, wh, null, item, InventoryClass.FG, q.signum() > 0 ? MovementKind.ADJUST_IN : MovementKind.ADJUST_OUT,
                q, "PCS", lot, serials, "TEST", UUID.randomUUID(), "1", null, null);
        return tx.execute(s -> posting.post(c));
    }

    @Test void factoryViewerSeesOwnFactoryStockOnly() throws Exception {
        post(fa, wa1, plain, "5", null, null);
        post(fa, wa2, plain, "6", null, null);
        post(fb, wb1, plain, "7", null, null);
        mvc.perform(get("/api/v1/stock").header("Authorization", viewerA.bearer()))
           .andExpect(status().isOk())
           .andExpect(jsonPath("$[*].warehouseId", hasItem(wa1.toString()))).andExpect(jsonPath("$[*].warehouseId", hasItem(wa2.toString())))
           .andExpect(jsonPath("$[*].warehouseId", not(hasItem(wb1.toString()))));
    }

    @Test void warehouseViewerSeesOnlyThatWarehouseInStockAndLedger() throws Exception {
        post(fa, wa1, plain, "5", null, null);
        post(fa, wa2, plain, "6", null, null);
        mvc.perform(get("/api/v1/stock").header("Authorization", whViewerA1.bearer()))
           .andExpect(jsonPath("$[*].warehouseId", hasItem(wa1.toString()))).andExpect(jsonPath("$[*].warehouseId", not(hasItem(wa2.toString()))));
        mvc.perform(get("/api/v1/stock/ledger").header("Authorization", whViewerA1.bearer()))
           .andExpect(jsonPath("$[*].warehouseId", hasItem(wa1.toString()))).andExpect(jsonPath("$[*].warehouseId", not(hasItem(wa2.toString()))));
    }

    @Test void organizationWideViewerSeesEveryFactory() throws Exception {
        post(fa, wa1, plain, "5", null, null);
        post(fb, wb1, plain, "7", null, null);
        mvc.perform(get("/api/v1/stock").param("itemId", plain.toString()).header("Authorization", adminOrg.bearer()))
           .andExpect(jsonPath("$[*].warehouseId", hasItem(wa1.toString()))).andExpect(jsonPath("$[*].warehouseId", hasItem(wb1.toString())));
    }

    @Test void filteringByAForeignWarehouseReturnsAnEmptyListNotAnError() throws Exception {
        post(fb, wb1, plain, "7", null, null);
        mvc.perform(get("/api/v1/stock").param("warehouseId", wb1.toString()).header("Authorization", viewerA.bearer()))
           .andExpect(status().isOk()).andExpect(jsonPath("$", empty()));
        mvc.perform(get("/api/v1/stock/ledger").param("warehouseId", wb1.toString()).header("Authorization", viewerA.bearer()))
           .andExpect(status().isOk()).andExpect(jsonPath("$", empty()));
    }

    @Test void zeroBalancesAreOmittedAndFiltersWork() throws Exception {
        post(fa, wa1, plain, "5", null, null);
        post(fa, wa1, plain, "-5", null, null);
        post(fa, wa1, serialItem, "1", null, List.of("SN-1"));
        mvc.perform(get("/api/v1/stock").param("warehouseId", wa1.toString()).header("Authorization", viewerA.bearer()))
           .andExpect(jsonPath("$[*].itemId", not(hasItem(plain.toString())))).andExpect(jsonPath("$[*].itemId", hasItem(serialItem.toString())));
        mvc.perform(get("/api/v1/stock").param("itemId", serialItem.toString()).param("inventoryClass", "RAW").header("Authorization", viewerA.bearer()))
           .andExpect(jsonPath("$", empty()));
    }

    @Test void ledgerIsNewestFirstWithACappedLimitAndListsSerials() throws Exception {
        post(fa, wa1, plain, "1", null, null);
        post(fa, wa1, plain, "2", null, null);
        post(fa, wa1, serialItem, "2", null, List.of("SN-A", "SN-B"));
        mvc.perform(get("/api/v1/stock/ledger").param("warehouseId", wa1.toString()).param("limit", "2").header("Authorization", viewerA.bearer()))
           .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(2)))
           .andExpect(jsonPath("$[0].itemId").value(serialItem.toString())).andExpect(jsonPath("$[0].serials", contains("SN-A", "SN-B")))
           .andExpect(jsonPath("$[1].qtyDeltaBase").value(2));
        mvc.perform(get("/api/v1/stock/ledger").param("limit", "100000").header("Authorization", viewerA.bearer())).andExpect(status().isOk());
    }

    @Test void lotsAndSerialsAreScopedToWhereTheyHaveMoved() throws Exception {
        post(fa, wa1, lotItem, "5", new LotSpec("LOT-A", null, null, null), null);
        post(fb, wb1, lotItem, "5", new LotSpec("LOT-B", null, null, null), null);
        post(fa, wa1, serialItem, "1", null, List.of("SER-A"));
        post(fb, wb1, serialItem, "1", null, List.of("SER-B"));
        mvc.perform(get("/api/v1/lots").param("itemId", lotItem.toString()).header("Authorization", viewerA.bearer()))
           .andExpect(jsonPath("$[*].lotNo", hasItem("LOT-A"))).andExpect(jsonPath("$[*].lotNo", not(hasItem("LOT-B"))));
        mvc.perform(get("/api/v1/serials").param("itemId", serialItem.toString()).header("Authorization", viewerA.bearer()))
           .andExpect(jsonPath("$[*].serialNo", hasItem("SER-A"))).andExpect(jsonPath("$[*].serialNo", not(hasItem("SER-B"))));
        mvc.perform(get("/api/v1/serials").param("serialNo", "SER-B").header("Authorization", viewerA.bearer())).andExpect(jsonPath("$", empty()));
        mvc.perform(get("/api/v1/serials").param("serialNo", "SER-B").header("Authorization", adminOrg.bearer())).andExpect(jsonPath("$[0].status").value("IN_STOCK"));
    }

    @Test void aSerialThatNowLivesInAnotherFactoryDoesNotRevealItsCurrentLocation() throws Exception {
        post(fa, wa1, serialItem, "1", null, List.of("SX"));
        post(fa, wa1, serialItem, "-1", null, List.of("SX"));
        post(fb, wb1, serialItem, "1", null, List.of("SX"));
        mvc.perform(get("/api/v1/serials").param("serialNo", "SX").header("Authorization", viewerA.bearer()))
           .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(1))).andExpect(jsonPath("$[0].status").value("ELSEWHERE"))
           .andExpect(jsonPath("$[0].warehouseId").doesNotExist()).andExpect(jsonPath("$[0].binId").doesNotExist());
        mvc.perform(get("/api/v1/serials").param("serialNo", "SX").header("Authorization", viewerB.bearer()))
           .andExpect(jsonPath("$[0].status").value("IN_STOCK")).andExpect(jsonPath("$[0].warehouseId").value(wb1.toString()));
        mvc.perform(get("/api/v1/serials").param("serialNo", "SX").header("Authorization", adminOrg.bearer()))
           .andExpect(jsonPath("$[0].status").value("IN_STOCK"));
    }

    @Test void reconciliationIsCleanAfterPostingsAndReversalsAndCatchesCorruption() throws Exception {
        post(fa, wa1, plain, "5", null, null);
        PostingResult mistake = post(fa, wa1, plain, "3", null, null);
        tx.execute(s -> posting.reverse(mistake.ledgerId(), UUID.randomUUID(), "mistake"));
        post(fa, wa1, lotItem, "4", new LotSpec("L1", null, null, null), null);
        mvc.perform(get("/api/v1/stock/reconcile").param("factoryId", fa.toString()).header("Authorization", viewerA.bearer()))
           .andExpect(status().isOk()).andExpect(jsonPath("$", empty()));
        jdbc.update("update inv.stock_balance set qty_on_hand = qty_on_hand + 1 where item_id = ? and warehouse_id = ?", plain, wa1);
        mvc.perform(get("/api/v1/stock/reconcile").param("factoryId", fa.toString()).header("Authorization", viewerA.bearer()))
           .andExpect(jsonPath("$", hasSize(1))).andExpect(jsonPath("$[0].itemId").value(plain.toString()))
           .andExpect(jsonPath("$[0].ledgerQty").value(5)).andExpect(jsonPath("$[0].balanceQty").value(6));
    }

    @Test void reconciliationOfAnotherFactoryIs404AndNoPermissionIs403() throws Exception {
        mvc.perform(get("/api/v1/stock/reconcile").param("factoryId", fb.toString()).header("Authorization", viewerA.bearer())).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/stock").header("Authorization", noInv.bearer())).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/stock/ledger").header("Authorization", noInv.bearer())).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/lots").header("Authorization", noInv.bearer())).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/serials").header("Authorization", noInv.bearer())).andExpect(status().isForbidden());
        assertThat(viewerB).isNotNull();
    }
}
