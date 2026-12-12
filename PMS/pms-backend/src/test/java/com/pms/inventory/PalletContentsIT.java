package com.pms.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.pms.support.PostgresIT;
import com.pms.support.TestDecoderConfig;
import com.pms.support.TestUsers;
import com.pms.support.TestUsers.User;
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
class PalletContentsIT extends PostgresIT {

    static final UUID NIL = new UUID(0, 0);
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    UUID fa, wa, wa2, bin, plain, lotItem, serialItem, inactiveItem, lot1, pal1, pal2;
    User mgr, viewer, mgrB, whOnlyOther;

    @BeforeEach
    void fixture() throws Exception {
        String tag = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID org = UUID.randomUUID(), le = UUID.randomUUID(), fb = UUID.randomUUID();
        jdbc.update("insert into org.organization(id, code, name) values (?, ?, 'O')", org, "OC" + tag);
        jdbc.update("insert into org.legal_entity(id, organization_id, code, name) values (?, ?, ?, 'LE')", le, org, "LC" + tag);
        fa = UUID.randomUUID();
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'F')", fa, org, le, "CA" + tag);
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'F')", fb, org, le, "CB" + tag);
        wa = UUID.randomUUID();
        wa2 = UUID.randomUUID();
        bin = UUID.randomUUID();
        jdbc.update("insert into org.warehouse(id, factory_id, code, name) values (?, ?, 'W1', 'W')", wa, fa);
        jdbc.update("insert into org.warehouse(id, factory_id, code, name) values (?, ?, 'W2', 'W')", wa2, fa);
        jdbc.update("insert into org.bin(id, warehouse_id, code) values (?, ?, 'B1')", bin, wa);
        plain = item("KG", false, false, true);
        lotItem = item("KG", true, false, true);
        serialItem = item("PCS", false, true, true);
        inactiveItem = item("KG", false, false, false);
        lot1 = UUID.randomUUID();
        jdbc.update("insert into inv.lot(id, item_id, lot_no) values (?, ?, 'LOT-1')", lot1, lotItem);
        mgr = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fa);
        viewer = TestUsers.create(jdbc, "VIEWER", "FACTORY", fa);
        mgrB = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fb);
        whOnlyOther = TestUsers.create(jdbc, "FACTORY_MANAGER", "WAREHOUSE", wa2);
        pal1 = pallet();
        pal2 = pallet();
    }

    private UUID item(String uom, boolean lot, boolean serial, boolean active) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into item.item(id, code, name, kind, base_uom, is_lot_tracked, is_serial_tracked) values (?, ?, 'PC item', 'RAW_MATERIAL', ?, ?, ?)", id, "C" + id.toString().substring(0, 10).toUpperCase(), uom, lot, serial);
        jdbc.update("insert into item.item_factory(id, item_id, factory_id, active) values (?, ?, ?, ?)", UUID.randomUUID(), id, fa, active);
        return id;
    }

    private UUID pallet() {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into inv.pallet(id, code, factory_id, warehouse_id, bin_id) values (?, ?, ?, ?, ?)", id, String.format("%018d", Math.abs(id.getMostSignificantBits() % 1_000_000_000_000_000_000L)), fa, wa, bin);
        return id;
    }

    private void stock(UUID item, UUID lot, String cls, String qty) {
        jdbc.update("insert into inv.stock_balance(factory_id, warehouse_id, bin_key, item_id, lot_key, inventory_class, bin_id, lot_id, qty_on_hand) values (?, ?, ?, ?, ?, ?, ?, ?, ?::numeric)",
                fa, wa, bin, item, lot == null ? NIL : lot, cls, bin, lot, qty);
    }

    private void serial(UUID item, String sn, String status, UUID where) {
        jdbc.update("insert into inv.serial_unit(id, item_id, serial_no, status, factory_id, warehouse_id, bin_id, inventory_class) values (?, ?, ?, ?, ?, ?, ?, 'RAW')", UUID.randomUUID(), item, sn, status, fa, wa, where);
    }

    private static String line(UUID item, String qty, String extra) {
        return "{\"itemId\":\"" + item + "\",\"qty\":" + qty + (extra == null ? "" : "," + extra) + "}";
    }

    private ResultActions putContents(User u, UUID pallet, String... lines) throws Exception {
        return mvc.perform(put("/api/v1/pallets/" + pallet + "/contents").header("Authorization", u.bearer()).contentType(MediaType.APPLICATION_JSON).content("{\"lines\":[" + String.join(",", lines) + "]}"));
    }

    private int contentRows(UUID pallet) { return jdbc.queryForObject("select count(*) from inv.pallet_content where pallet_id = ?", Integer.class, pallet); }

    @Test void contentIsReplacedAndShownWithConsistency() throws Exception {
        stock(plain, null, "RAW", "10");
        putContents(mgr, pal1, line(plain, "6", null)).andExpect(status().isOk()).andExpect(jsonPath("$.contents", hasSize(1))).andExpect(jsonPath("$.contents[0].qty").value(6))
            .andExpect(jsonPath("$.contents[0].uom").value("KG")).andExpect(jsonPath("$.consistent").value(true));
        putContents(mgr, pal1, line(plain, "2", null)).andExpect(jsonPath("$.contents[0].qty").value(2));
        putContents(mgr, pal1).andExpect(status().isOk()).andExpect(jsonPath("$.contents", hasSize(0)));
        assertThat(contentRows(pal1)).isZero();
    }

    @Test void contentCannotExceedUnpalletizedStock() throws Exception {
        stock(plain, null, "RAW", "10");
        putContents(mgr, pal1, line(plain, "11", null)).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("only 10")));
        putContents(mgr, pal1, line(plain, "6", null)).andExpect(status().isOk());
        putContents(mgr, pal2, line(plain, "5", null)).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("only 4")));
        putContents(mgr, pal2, line(plain, "4", null)).andExpect(status().isOk());
        putContents(mgr, pal1, line(plain, "6", null)).andExpect(status().isOk()); // re-saving its own lines does not count against itself
        putContents(mgr, pal1, line(plain, "1", "\"inventoryClass\":\"FG\"")).andExpect(status().isUnprocessableEntity());   // no FG stock
    }

    @Test void validationRules() throws Exception {
        stock(plain, null, "RAW", "10");
        stock(lotItem, lot1, "RAW", "10");
        putContents(mgr, pal1, line(plain, "0", null)).andExpect(status().isUnprocessableEntity());
        putContents(mgr, pal1, line(plain, "-1", null)).andExpect(status().isUnprocessableEntity());
        putContents(mgr, pal1, line(plain, "1", "\"lotNo\":\"X\"")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("not lot tracked")));
        putContents(mgr, pal1, line(lotItem, "1", null)).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("lot is required")));
        putContents(mgr, pal1, line(lotItem, "1", "\"lotNo\":\"NOPE\"")).andExpect(status().isUnprocessableEntity());
        putContents(mgr, pal1, line(lotItem, "3", "\"lotNo\":\"LOT-1\"")).andExpect(status().isOk()).andExpect(jsonPath("$.contents[0].lotNo").value("LOT-1"));
        putContents(mgr, pal1, line(plain, "1", null), line(plain, "2", null)).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("twice")));
        putContents(mgr, pal1, line(inactiveItem, "1", null)).andExpect(status().isUnprocessableEntity());
        putContents(mgr, pal1, line(plain, "1", "\"inventoryClass\":\"IN_TRANSIT_OUT\"")).andExpect(status().isUnprocessableEntity());
        putContents(mgr, pal1, line(plain, "1", "\"serials\":[\"S\"]")).andExpect(status().isUnprocessableEntity());
        putContents(mgr, pal1, line(plain, "0.00001", null)).andExpect(status().isBadRequest());
        putContents(mgr, pal1, line(UUID.randomUUID(), "1", null)).andExpect(status().isUnprocessableEntity());
        assertThat(contentRows(pal1)).isEqualTo(1);   // failed attempts changed nothing
    }

    @Test void serialRules() throws Exception {
        stock(serialItem, null, "RAW", "3");
        serial(serialItem, "S1", "IN_STOCK", bin);
        serial(serialItem, "S2", "IN_STOCK", bin);
        serial(serialItem, "S3", "IN_STOCK", null);          // same warehouse but not in the pallet's bin
        serial(serialItem, "S4", "ADJUSTED_OUT", bin);
        putContents(mgr, pal1, line(serialItem, "2", "\"serials\":[\"S1\"]")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("does not match")));
        putContents(mgr, pal1, line(serialItem, "1.5", "\"serials\":[\"S1\"]")).andExpect(status().isUnprocessableEntity());
        putContents(mgr, pal1, line(serialItem, "2", "\"serials\":[\"S1\",\"S1\"]")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("more than once")));
        putContents(mgr, pal1, line(serialItem, "1", "\"serials\":[\"S3\"]")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("not in stock")));
        putContents(mgr, pal1, line(serialItem, "1", "\"serials\":[\"S4\"]")).andExpect(status().isUnprocessableEntity());
        putContents(mgr, pal1, line(serialItem, "1", "\"serials\":[\"NOPE\"]")).andExpect(status().isUnprocessableEntity());
        putContents(mgr, pal1, line(serialItem, "1", "\"serials\":[null]")).andExpect(status().isUnprocessableEntity());
        putContents(mgr, pal1, line(serialItem, "2", "\"serials\":[\"S1\",\"S2\"]")).andExpect(status().isOk()).andExpect(jsonPath("$.contents[0].serials", hasSize(2)));
        putContents(mgr, pal2, line(serialItem, "1", "\"serials\":[\"S1\"]")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("already on another pallet")));
    }

    @Test void onlyOpenPalletsWithoutOpenTasksCanChange() throws Exception {
        stock(plain, null, "RAW", "10");
        putContents(mgr, pal1, line(plain, "2", null)).andExpect(status().isOk());
        jdbc.update("insert into inv.putaway_task(id, no, factory_id, warehouse_id, pallet_id, to_bin_id) values (?, ?, ?, ?, ?, ?)", UUID.randomUUID(), "PUT-" + pal1, fa, wa, pal1, UUID.randomUUID());
        putContents(mgr, pal1, line(plain, "3", null)).andExpect(status().isConflict()).andExpect(jsonPath("$.message", containsString("putaway")));
        jdbc.update("update inv.putaway_task set status = 'CANCELLED' where pallet_id = ?", pal1);
        mvc.perform(post("/api/v1/pallets/" + pal1 + "/close").header("Authorization", mgr.bearer())).andExpect(status().isOk());
        putContents(mgr, pal1, line(plain, "3", null)).andExpect(status().isConflict()).andExpect(jsonPath("$.message", containsString("open pallet")));
    }

    @Test void consistencyFlagsDriftWhenStockIsWithdrawnLater() throws Exception {
        stock(plain, null, "RAW", "10");
        putContents(mgr, pal1, line(plain, "6", null)).andExpect(status().isOk());
        jdbc.update("update inv.stock_balance set qty_on_hand = 4 where item_id = ?", plain);
        mvc.perform(get("/api/v1/pallets/" + pal1).header("Authorization", mgr.bearer())).andExpect(status().isOk()).andExpect(jsonPath("$.consistent").value(false));
    }

    @Test void scopeAndPermissions() throws Exception {
        stock(plain, null, "RAW", "10");
        putContents(viewer, pal1, line(plain, "1", null)).andExpect(status().isForbidden());
        putContents(mgrB, pal1, line(plain, "1", null)).andExpect(status().isNotFound());
        putContents(whOnlyOther, pal1, line(plain, "1", null)).andExpect(status().isNotFound());
        assertThat(contentRows(pal1)).isZero();
    }

    @Test void twoPalletsRacingForTheSameSerialOnlyOneWins() throws Exception {
        stock(serialItem, null, "RAW", "2");
        serial(serialItem, "S1", "IN_STOCK", bin);
        serial(serialItem, "S2", "IN_STOCK", bin);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Callable<Integer> a = () -> { go.await(); return putContents(mgr, pal1, line(serialItem, "1", "\"serials\":[\"S1\"]")).andReturn().getResponse().getStatus(); };
            Callable<Integer> b = () -> { go.await(); return putContents(mgr, pal2, line(serialItem, "1", "\"serials\":[\"S1\"]")).andReturn().getResponse().getStatus(); };
            Future<Integer> fa1 = pool.submit(a), fb1 = pool.submit(b);
            go.countDown();
            assertThat(List.of(fa1.get(), fb1.get())).containsExactlyInAnyOrder(200, 422);
        } finally {
            pool.shutdownNow();
        }
        assertThat(jdbc.queryForObject("select count(*) from inv.pallet_content where item_id = ? and 'S1' = any(serials)", Integer.class, serialItem)).isEqualTo(1);
    }

    @Test void foreignIdsInTheBodyAreRefused() throws Exception {
        stock(plain, null, "RAW", "10");
        stock(lotItem, lot1, "RAW", "10");
        UUID otherItemLot = UUID.randomUUID();
        jdbc.update("insert into inv.lot(id, item_id, lot_no) values (?, ?, 'LOT-X')", otherItemLot, plain);
        putContents(mgr, pal1, line(lotItem, "1", "\"lotId\":\"" + otherItemLot + "\"")).andExpect(status().isUnprocessableEntity());      // a lot of another item
        putContents(mgr, pal1, line(plain, "1", "\"lotId\":\"" + lot1 + "\"")).andExpect(status().isUnprocessableEntity());                // lot on a non-lot item
        UUID otherFactoryItem = UUID.randomUUID();
        jdbc.update("insert into item.item(id, code, name, kind, base_uom) values (?, ?, 'FX', 'RAW_MATERIAL', 'KG')", otherFactoryItem, "FX" + otherFactoryItem.toString().substring(0, 8).toUpperCase());
        User clerk = TestUsers.create(jdbc, "FACTORY_MANAGER", "WAREHOUSE", wa);
        putContents(clerk, pal1, line(otherFactoryItem, "1", null)).andExpect(status().isUnprocessableEntity());                               // not active in this factory
        putContents(clerk, pal1, line(inactiveItem, "1", null)).andExpect(status().isUnprocessableEntity());
        assertThat(contentRows(pal1)).isZero();
    }

    @Test void aVeryLargeSerialQuantityIsAValidationErrorNotAServerError() throws Exception {
        stock(serialItem, null, "RAW", "1");
        putContents(mgr, pal1, line(serialItem, "3000000000", "\"serials\":[\"S1\"]")).andExpect(status().isUnprocessableEntity());
    }

    @Test void twoPalletsRacingForTheSameStockOnlyOneWins() throws Exception {
        stock(plain, null, "RAW", "10");
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Callable<Integer> a = () -> { go.await(); return putContents(mgr, pal1, line(plain, "6", null)).andReturn().getResponse().getStatus(); };
            Callable<Integer> b = () -> { go.await(); return putContents(mgr, pal2, line(plain, "6", null)).andReturn().getResponse().getStatus(); };
            Future<Integer> fa1 = pool.submit(a), fb1 = pool.submit(b);
            go.countDown();
            assertThat(List.of(fa1.get(), fb1.get())).containsExactlyInAnyOrder(200, 422);
        } finally {
            pool.shutdownNow();
        }
        assertThat(contentRows(pal1) + contentRows(pal2)).isEqualTo(1);
    }
}
