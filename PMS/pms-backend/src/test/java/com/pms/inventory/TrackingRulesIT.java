package com.pms.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.pms.platform.web.BusinessRuleException;
import com.pms.support.PostgresIT;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class TrackingRulesIT extends PostgresIT {

    @Autowired InventoryPostingService posting;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager txm;

    UUID factory, warehouse, otherWarehouse, bin, plain, lotItem, shelfItem, serialItem, bothItem;
    TransactionTemplate tx;

    @BeforeEach
    void fixture() {
        tx = new TransactionTemplate(txm);
        String tag = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID org = UUID.randomUUID(), le = UUID.randomUUID();
        factory = UUID.randomUUID();
        jdbc.update("insert into org.organization(id, code, name) values (?, ?, 'O')", org, "OT" + tag);
        jdbc.update("insert into org.legal_entity(id, organization_id, code, name) values (?, ?, ?, 'LE')", le, org, "LT" + tag);
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'F')", factory, org, le, "FT" + tag);
        warehouse = UUID.randomUUID();
        otherWarehouse = UUID.randomUUID();
        jdbc.update("insert into org.warehouse(id, factory_id, code, name) values (?, ?, 'W1', 'W1')", warehouse, factory);
        jdbc.update("insert into org.warehouse(id, factory_id, code, name) values (?, ?, 'W2', 'W2')", otherWarehouse, factory);
        bin = UUID.randomUUID();
        jdbc.update("insert into org.bin(id, warehouse_id, code) values (?, ?, 'B1')", bin, warehouse);
        plain = item(false, false, null);
        lotItem = item(true, false, null);
        shelfItem = item(true, false, 30);
        serialItem = item(false, true, null);
        bothItem = item(true, true, null);
    }

    private UUID item(boolean lot, boolean serial, Integer shelfLife) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into item.item(id, code, name, kind, base_uom, is_lot_tracked, is_serial_tracked, shelf_life_days) values (?, ?, 'Tracked', 'FINISHED_GOOD', 'PCS', ?, ?, ?)",
                id, "T" + id.toString().substring(0, 10).toUpperCase(), lot, serial, shelfLife);
        jdbc.update("insert into item.item_factory(id, item_id, factory_id, active) values (?, ?, ?, true)", UUID.randomUUID(), id, factory);
        return id;
    }

    private PostingCommand cmd(UUID item, UUID wh, MovementKind kind, String qty, LotSpec lot, List<String> serials) {
        return new PostingCommand(factory, wh, wh.equals(warehouse) ? bin : null, item, InventoryClass.FG, kind, new BigDecimal(qty), "PCS", lot, serials, "TEST", UUID.randomUUID(), "1", null, null);
    }

    private PostingCommand in(UUID item, String qty, LotSpec lot, List<String> serials) { return cmd(item, warehouse, MovementKind.ADJUST_IN, qty, lot, serials); }
    private PostingCommand out(UUID item, String qty, LotSpec lot, List<String> serials) { return cmd(item, warehouse, MovementKind.ADJUST_OUT, qty, lot, serials); }
    private PostingResult post(PostingCommand c) { return tx.execute(s -> posting.post(c)); }
    private static LotSpec lot(String no) { return new LotSpec(no, null, null, null); }

    private int count(String table, UUID item) { return jdbc.queryForObject("select count(*) from " + table + " where item_id = ?", Integer.class, item); }
    private String serialStatus(UUID item, String serial) { return jdbc.queryForObject("select status from inv.serial_unit where item_id = ? and serial_no = ?", String.class, item, serial); }

    @Test void lotTrackedItemsNeedALotAndPlainItemsMustNotHaveOne() {
        assertThatThrownBy(() -> post(in(lotItem, "5", null, null))).isInstanceOf(BusinessRuleException.class).hasMessageContaining("lot");
        assertThatThrownBy(() -> post(in(plain, "5", lot("L1"), null))).isInstanceOf(BusinessRuleException.class).hasMessageContaining("lot");
        assertThat(count("inv.stock_ledger", lotItem) + count("inv.stock_ledger", plain)).isZero();
    }

    @Test void samelotNumberSharesOneLotAndBalancesAreKeptPerLot() {
        post(in(lotItem, "5", lot("L-100"), null));
        post(in(lotItem, "2", lot("L-100"), null));
        post(in(lotItem, "3", lot("L-200"), null));
        assertThat(count("inv.lot", lotItem)).isEqualTo(2);
        assertThat(jdbc.queryForObject("select qty_on_hand from inv.stock_balance b join inv.lot l on l.id = b.lot_id where b.item_id = ? and l.lot_no = 'L-100'", BigDecimal.class, lotItem).compareTo(new BigDecimal("7"))).isZero();
        post(out(lotItem, "-4", lot("L-100"), null));
        assertThat(jdbc.queryForObject("select qty_on_hand from inv.stock_balance b join inv.lot l on l.id = b.lot_id where b.item_id = ? and l.lot_no = 'L-100'", BigDecimal.class, lotItem).compareTo(new BigDecimal("3"))).isZero();
    }

    @Test void withdrawingFromAnUnknownLotOrAnotherItemsLotIsRefused() {
        post(in(lotItem, "5", lot("L-1"), null));
        assertThatThrownBy(() -> post(out(lotItem, "-1", lot("NOPE"), null))).isInstanceOf(BusinessRuleException.class);
        UUID foreignLot = jdbc.queryForObject("select id from inv.lot where item_id = ?", UUID.class, lotItem);
        post(in(shelfItem, "1", new LotSpec("S-1", null, Instant.now(), null), null));
        assertThatThrownBy(() -> post(out(shelfItem, "-1", new LotSpec(null, foreignLot, null, null), null))).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> post(out(lotItem, "-9", lot("L-1"), null))).isInstanceOf(BusinessRuleException.class).hasMessageContaining("Insufficient");
    }

    @Test void shelfLifeDerivesTheExpiryAndExistingLotsKeepTheirOwn() {
        Instant made = Instant.parse("2026-03-01T00:00:00Z");
        post(in(shelfItem, "5", new LotSpec("S-1", null, made, null), null));
        Instant expires = jdbc.queryForObject("select expires_at from inv.lot where item_id = ? and lot_no = 'S-1'", Timestamp.class, shelfItem).toInstant();
        assertThat(expires).isEqualTo(made.plus(Duration.ofDays(30)));
        post(in(shelfItem, "1", new LotSpec("S-1", null, made, Instant.parse("2030-01-01T00:00:00Z")), null));
        assertThat(jdbc.queryForObject("select expires_at from inv.lot where item_id = ? and lot_no = 'S-1'", Timestamp.class, shelfItem).toInstant()).isEqualTo(expires);
        assertThatThrownBy(() -> post(in(shelfItem, "1", lot("S-2"), null))).isInstanceOf(BusinessRuleException.class).hasMessageContaining("expiry");
        post(in(shelfItem, "1", new LotSpec("S-3", null, null, Instant.parse("2027-01-01T00:00:00Z")), null));
    }

    @Test void serialCountMustEqualAWholeQuantity() {
        assertThatThrownBy(() -> post(in(serialItem, "3", null, List.of("A", "B")))).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> post(in(serialItem, "1.5", null, List.of("A")))).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> post(in(serialItem, "2", null, List.of("A", "A")))).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> post(in(serialItem, "1", null, null))).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> post(in(plain, "1", null, List.of("A")))).isInstanceOf(BusinessRuleException.class);
        assertThat(count("inv.stock_ledger", serialItem)).isZero();
    }

    @Test void aSerialAlreadyInStockCannotBeReceivedAgain() {
        post(in(serialItem, "1", null, List.of("SN-1")));
        assertThatThrownBy(() -> post(in(serialItem, "1", null, List.of("SN-1")))).isInstanceOf(BusinessRuleException.class);
        assertThat(count("inv.serial_unit", serialItem)).isEqualTo(1);
    }

    @Test void removingASerialNeedsItToBeInStockAtThatLocation() {
        post(in(serialItem, "2", null, List.of("SN-1", "SN-2")));
        assertThatThrownBy(() -> post(out(serialItem, "-1", null, List.of("SN-9")))).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> post(cmd(serialItem, otherWarehouse, MovementKind.ADJUST_OUT, "-1", null, List.of("SN-1")))).isInstanceOf(BusinessRuleException.class);
        post(out(serialItem, "-1", null, List.of("SN-1")));
        assertThat(serialStatus(serialItem, "SN-1")).isEqualTo("ADJUSTED_OUT");
        assertThat(serialStatus(serialItem, "SN-2")).isEqualTo("IN_STOCK");
        assertThatThrownBy(() -> post(out(serialItem, "-1", null, List.of("SN-1")))).isInstanceOf(BusinessRuleException.class);
        assertThat(jdbc.queryForObject("select count(*) from inv.stock_ledger_serial ls join inv.serial_unit u on u.id = ls.serial_unit_id where u.item_id = ?", Integer.class, serialItem)).isEqualTo(3);
    }

    @Test void aSerialCanOnlyBeRemovedFromTheClassItWasReceivedInto() {
        post(cmd(serialItem, warehouse, MovementKind.ADJUST_IN, "1", null, List.of("SN-FG")));       // received as FG (helper default)
        PostingCommand rawIn = new PostingCommand(factory, warehouse, bin, serialItem, InventoryClass.RAW, MovementKind.ADJUST_IN, BigDecimal.ONE, "PCS", null, List.of("SN-RAW"), "TEST", UUID.randomUUID(), "1", null, null);
        tx.execute(s -> posting.post(rawIn));
        PostingCommand wrongClass = new PostingCommand(factory, warehouse, bin, serialItem, InventoryClass.FG, MovementKind.ADJUST_OUT, BigDecimal.ONE.negate(), "PCS", null, List.of("SN-RAW"), "TEST", UUID.randomUUID(), "1", null, null);
        assertThatThrownBy(() -> tx.execute(s -> posting.post(wrongClass))).isInstanceOf(BusinessRuleException.class).hasMessageContaining("not in stock");
        assertThat(serialStatus(serialItem, "SN-RAW")).isEqualTo("IN_STOCK");
        assertThat(jdbc.queryForObject("select qty_on_hand from inv.stock_balance where item_id = ? and inventory_class = 'FG'", BigDecimal.class, serialItem).compareTo(BigDecimal.ONE)).isZero();
    }

    @Test void reversingSerialMovementsRestoresTheirStates() {
        PostingResult received = post(in(serialItem, "1", null, List.of("SN-1")));
        PostingResult removed = post(out(serialItem, "-1", null, List.of("SN-1")));
        tx.execute(s -> posting.reverse(removed.ledgerId(), UUID.randomUUID(), "oops"));
        assertThat(serialStatus(serialItem, "SN-1")).isEqualTo("IN_STOCK");
        tx.execute(s -> posting.reverse(received.ledgerId(), UUID.randomUUID(), "wrong"));
        assertThat(serialStatus(serialItem, "SN-1")).isEqualTo("ADJUSTED_OUT");
    }

    @Test void aFailedSerialPostingLeavesNoLotSerialOrLedgerRows() {
        assertThatThrownBy(() -> post(in(bothItem, "3", lot("B-1"), List.of("X", "Y")))).isInstanceOf(BusinessRuleException.class);
        assertThat(count("inv.stock_ledger", bothItem) + count("inv.serial_unit", bothItem) + count("inv.lot", bothItem)).isZero();
        assertThatThrownBy(() -> tx.execute(s -> {
            posting.post(in(bothItem, "1", lot("B-1"), List.of("X")));
            return posting.post(in(bothItem, "1", lot("B-1"), List.of("X")));
        })).isInstanceOf(BusinessRuleException.class);
        assertThat(count("inv.stock_ledger", bothItem) + count("inv.serial_unit", bothItem) + count("inv.lot", bothItem)).isZero();
    }

    @Test void repostingTheSameKeyWithANewLotNumberIsAConflictAndLeavesNoOrphanLot() {
        UUID doc = UUID.randomUUID();
        PostingCommand first = new PostingCommand(factory, warehouse, bin, lotItem, InventoryClass.FG, MovementKind.ADJUST_IN, new BigDecimal("3"), "PCS", lot("L-ONE"), null, "TEST", doc, "1", null, null);
        PostingCommand again = new PostingCommand(factory, warehouse, bin, lotItem, InventoryClass.FG, MovementKind.ADJUST_IN, new BigDecimal("3"), "PCS", lot("L-TWO"), null, "TEST", doc, "1", null, null);
        tx.execute(s -> posting.post(first));
        assertThatThrownBy(() -> tx.execute(s -> posting.post(again))).isInstanceOf(com.pms.platform.web.ConflictException.class);
        assertThat(count("inv.lot", lotItem)).isEqualTo(1);
    }

    @Test void itemsTrackedByLotAndSerialKeepBoth() {
        post(in(bothItem, "2", lot("B-7"), List.of("S1", "S2")));
        assertThat(jdbc.queryForObject("select lot_id is not null from inv.serial_unit where item_id = ? and serial_no = 'S1'", Boolean.class, bothItem)).isTrue();
        post(out(bothItem, "-1", lot("B-7"), List.of("S1")));
        assertThat(serialStatus(bothItem, "S1")).isEqualTo("ADJUSTED_OUT");
    }
}
