package com.pms.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.pms.item.ItemUsageChecker;
import com.pms.platform.web.BusinessRuleException;
import com.pms.support.PostgresIT;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class PostingServiceIT extends PostgresIT {

    @Autowired InventoryPostingService posting;
    @Autowired ItemUsageChecker usage;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager txm;

    UUID factory, otherFactory, warehouse, otherWarehouse, bin, otherBin, plain, boxed, inactiveItem, notActivated;
    TransactionTemplate tx;

    @BeforeEach
    void fixture() {
        tx = new TransactionTemplate(txm);
        String tag = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID org = UUID.randomUUID(), le = UUID.randomUUID();
        factory = UUID.randomUUID();
        otherFactory = UUID.randomUUID();
        jdbc.update("insert into org.organization(id, code, name) values (?, ?, 'O')", org, "OP" + tag);
        jdbc.update("insert into org.legal_entity(id, organization_id, code, name) values (?, ?, ?, 'LE')", le, org, "LP" + tag);
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'F')", factory, org, le, "FP" + tag);
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'F2')", otherFactory, org, le, "FQ" + tag);
        warehouse = UUID.randomUUID();
        otherWarehouse = UUID.randomUUID();
        jdbc.update("insert into org.warehouse(id, factory_id, code, name) values (?, ?, 'W1', 'W1')", warehouse, factory);
        jdbc.update("insert into org.warehouse(id, factory_id, code, name) values (?, ?, 'W2', 'W2')", otherWarehouse, factory);
        bin = UUID.randomUUID();
        otherBin = UUID.randomUUID();
        jdbc.update("insert into org.bin(id, warehouse_id, code) values (?, ?, 'B1')", bin, warehouse);
        jdbc.update("insert into org.bin(id, warehouse_id, code) values (?, ?, 'B2')", otherBin, otherWarehouse);
        plain = item("KG", "ACTIVE", true);
        boxed = item("PCS", "ACTIVE", true);
        jdbc.update("insert into item.uom_conversion(id, item_id, from_uom, to_uom, factor) values (?, ?, 'CTN', 'PCS', 12)", UUID.randomUUID(), boxed);
        inactiveItem = item("KG", "INACTIVE", true);
        notActivated = item("KG", "ACTIVE", false);
    }

    private UUID item(String baseUom, String status, boolean activate) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into item.item(id, code, name, kind, base_uom, status) values (?, ?, 'Posting item', 'RAW_MATERIAL', ?, ?)",
                id, "P" + id.toString().substring(0, 10).toUpperCase(), baseUom, status);
        if (activate) {
            jdbc.update("insert into item.item_factory(id, item_id, factory_id, active) values (?, ?, ?, true)", UUID.randomUUID(), id, factory);
        }
        return id;
    }

    private PostingCommand cmd(UUID item, MovementKind kind, String qty, String uom, UUID docId, String line) {
        return new PostingCommand(factory, warehouse, bin, item, InventoryClass.RAW, kind, new BigDecimal(qty), uom, null, null, "TEST", docId, line, null, null);
    }

    private PostingResult post(PostingCommand c) { return tx.execute(s -> posting.post(c)); }

    private int ledgerRows(UUID item) { return jdbc.queryForObject("select count(*) from inv.stock_ledger where item_id = ?", Integer.class, item); }

    private BigDecimal balance(UUID item) {
        List<BigDecimal> rows = jdbc.queryForList("select qty_on_hand from inv.stock_balance where item_id = ? and warehouse_id = ?", BigDecimal.class, item, warehouse);
        return rows.isEmpty() ? BigDecimal.ZERO : rows.get(0);
    }

    private static void assertQty(BigDecimal actual, String expected) {
        assertThat(actual.compareTo(new BigDecimal(expected))).as("%s vs %s", actual, expected).isZero();
    }

    @Test void positivePostCreatesALedgerEntryAndABalance() {
        PostingResult r = post(cmd(plain, MovementKind.ADJUST_IN, "5", "KG", UUID.randomUUID(), "1"));
        assertThat(r.duplicate()).isFalse();
        assertQty(r.qtyBase(), "5");
        assertQty(r.balanceAfter(), "5");
        assertThat(ledgerRows(plain)).isEqualTo(1);
        assertQty(balance(plain), "5");
    }

    @Test void repeatingTheSameSourceLineIsADuplicateAndChangesNothing() {
        UUID doc = UUID.randomUUID();
        PostingResult first = post(cmd(plain, MovementKind.ADJUST_IN, "5", "KG", doc, "1"));
        PostingResult second = post(cmd(plain, MovementKind.ADJUST_IN, "5", "KG", doc, "1"));
        assertThat(second.duplicate()).isTrue();
        assertThat(second.ledgerId()).isEqualTo(first.ledgerId());
        assertThat(ledgerRows(plain)).isEqualTo(1);
        assertQty(balance(plain), "5");
    }

    @Test void repostingTheSameKeyWithDifferentDetailsIsAConflictNotASilentDuplicate() {
        UUID doc = UUID.randomUUID();
        post(cmd(plain, MovementKind.ADJUST_IN, "5", "KG", doc, "1"));
        assertThatThrownBy(() -> post(cmd(plain, MovementKind.ADJUST_IN, "6", "KG", doc, "1"))).isInstanceOf(com.pms.platform.web.ConflictException.class);
        assertThatThrownBy(() -> post(cmd(boxed, MovementKind.ADJUST_IN, "5", "PCS", doc, "1"))).isInstanceOf(com.pms.platform.web.ConflictException.class);
        PostingCommand otherWarehouseCmd = new PostingCommand(factory, otherWarehouse, null, plain, InventoryClass.RAW, MovementKind.ADJUST_IN, new BigDecimal("5"), "KG", null, null, "TEST", doc, "1", null, null);
        assertThatThrownBy(() -> post(otherWarehouseCmd)).isInstanceOf(com.pms.platform.web.ConflictException.class);
        assertThat(ledgerRows(plain)).isEqualTo(1);
        assertQty(balance(plain), "5");
    }

    @Test void reusingACommandIdForADifferentSourceLineIsAConflict() {
        UUID commandId = UUID.randomUUID();
        PostingCommand first = new PostingCommand(factory, warehouse, bin, plain, InventoryClass.RAW, MovementKind.ADJUST_IN, new BigDecimal("2"), "KG", null, null, "TEST", UUID.randomUUID(), "1", commandId, null);
        PostingCommand second = new PostingCommand(factory, warehouse, bin, plain, InventoryClass.RAW, MovementKind.ADJUST_IN, new BigDecimal("2"), "KG", null, null, "TEST", UUID.randomUUID(), "1", commandId, null);
        post(first);
        assertThatThrownBy(() -> post(second)).isInstanceOf(com.pms.platform.web.ConflictException.class);
        assertThat(ledgerRows(plain)).isEqualTo(1);
    }

    @Test void aRetryAfterTheItemWasDeactivatedIsStillAnIdempotentSuccess() {
        UUID doc = UUID.randomUUID();
        PostingResult first = post(cmd(plain, MovementKind.ADJUST_IN, "5", "KG", doc, "1"));
        jdbc.update("update item.item set status = 'INACTIVE' where id = ?", plain);
        PostingResult retry = post(cmd(plain, MovementKind.ADJUST_IN, "5", "KG", doc, "1"));
        assertThat(retry.duplicate()).isTrue();
        assertThat(retry.ledgerId()).isEqualTo(first.ledgerId());
    }

    @Test void concurrentIdenticalPostsApplyExactlyOnce() throws Exception {
        UUID doc = UUID.randomUUID();
        ExecutorService pool = Executors.newFixedThreadPool(8);
        List<Future<PostingResult>> futures = new ArrayList<>();
        for (int i = 0; i < 8; i++) futures.add(pool.submit(() -> post(cmd(plain, MovementKind.ADJUST_IN, "7", "KG", doc, "1"))));
        int duplicates = 0;
        for (Future<PostingResult> f : futures) if (f.get().duplicate()) duplicates++;
        pool.shutdown();
        assertThat(duplicates).isEqualTo(7);
        assertThat(ledgerRows(plain)).isEqualTo(1);
        assertQty(balance(plain), "7");
    }

    @Test void withdrawingMoreThanIsInStockFailsAndLeavesNothingBehind() {
        post(cmd(plain, MovementKind.ADJUST_IN, "5", "KG", UUID.randomUUID(), "1"));
        assertThatThrownBy(() -> post(cmd(plain, MovementKind.ADJUST_OUT, "-6", "KG", UUID.randomUUID(), "1")))
                .isInstanceOf(BusinessRuleException.class).hasMessageContaining("Insufficient stock");
        assertThat(ledgerRows(plain)).isEqualTo(1);
        assertQty(balance(plain), "5");
    }

    @Test void concurrentWithdrawalsCanNeverOversell() throws Exception {
        post(cmd(plain, MovementKind.ADJUST_IN, "10", "KG", UUID.randomUUID(), "1"));
        ExecutorService pool = Executors.newFixedThreadPool(10);
        AtomicInteger ok = new AtomicInteger(), refused = new AtomicInteger();
        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            futures.add(pool.submit(() -> {
                try {
                    post(cmd(plain, MovementKind.ADJUST_OUT, "-1", "KG", UUID.randomUUID(), "1"));
                    ok.incrementAndGet();
                } catch (BusinessRuleException e) {
                    refused.incrementAndGet();
                }
            }));
        }
        for (Future<?> f : futures) f.get();
        pool.shutdown();
        assertThat(ok.get()).isEqualTo(10);
        assertThat(refused.get()).isEqualTo(10);
        assertQty(balance(plain), "0");
        assertThat(jdbc.queryForObject("select count(*) from inv.stock_ledger where item_id = ? and qty_delta < 0", Integer.class, plain)).isEqualTo(10);
    }

    @Test void quantitiesInAnotherUnitAreConvertedToTheBaseUnit() {
        PostingResult r = post(cmd(boxed, MovementKind.ADJUST_IN, "2", "CTN", UUID.randomUUID(), "1"));
        assertQty(r.qtyBase(), "24");
        assertQty(balance(boxed), "24");
        assertQty(jdbc.queryForObject("select qty_delta from inv.stock_ledger where item_id = ?", BigDecimal.class, boxed), "2");
        assertThat(jdbc.queryForObject("select uom from inv.stock_ledger where item_id = ?", String.class, boxed)).isEqualTo("CTN");
    }

    @Test void invalidCommandsAreRejectedWithoutSideEffects() {
        UUID doc = UUID.randomUUID();
        assertThatThrownBy(() -> post(cmd(UUID.randomUUID(), MovementKind.ADJUST_IN, "1", "KG", doc, "1"))).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> post(cmd(inactiveItem, MovementKind.ADJUST_IN, "1", "KG", doc, "1"))).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> post(cmd(notActivated, MovementKind.ADJUST_IN, "1", "KG", doc, "1"))).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> post(cmd(plain, MovementKind.ADJUST_IN, "0", "KG", doc, "1"))).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> post(cmd(plain, MovementKind.ADJUST_IN, "-1", "KG", doc, "1"))).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> post(cmd(plain, MovementKind.ADJUST_OUT, "1", "KG", doc, "1"))).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> post(cmd(plain, MovementKind.ADJUST_IN, "1", "NOPE", doc, "1"))).isInstanceOf(BusinessRuleException.class);
        PostingCommand binElsewhere = new PostingCommand(factory, warehouse, otherBin, plain, InventoryClass.RAW, MovementKind.ADJUST_IN, BigDecimal.ONE, "KG", null, null, "TEST", doc, "1", null, null);
        assertThatThrownBy(() -> post(binElsewhere)).isInstanceOf(BusinessRuleException.class);
        PostingCommand wrongFactory = new PostingCommand(otherFactory, warehouse, bin, plain, InventoryClass.RAW, MovementKind.ADJUST_IN, BigDecimal.ONE, "KG", null, null, "TEST", doc, "1", null, null);
        assertThatThrownBy(() -> post(wrongFactory)).isInstanceOf(BusinessRuleException.class);
        assertThat(ledgerRows(plain)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from inv.stock_balance where warehouse_id = ?", Integer.class, warehouse)).isZero();
    }

    @Test void reversalRestoresTheBalanceIsIdempotentAndCannotBeReversed() {
        PostingResult in = post(cmd(plain, MovementKind.ADJUST_IN, "5", "KG", UUID.randomUUID(), "1"));
        PostingResult rev = tx.execute(s -> posting.reverse(in.ledgerId(), UUID.randomUUID(), "entered twice"));
        assertThat(rev.duplicate()).isFalse();
        assertQty(balance(plain), "0");
        assertThat(jdbc.queryForObject("select reverses_ledger_id from inv.stock_ledger where id = ?", UUID.class, rev.ledgerId())).isEqualTo(in.ledgerId());
        PostingResult again = tx.execute(s -> posting.reverse(in.ledgerId(), UUID.randomUUID(), "retry"));
        assertThat(again.duplicate()).isTrue();
        assertThat(again.ledgerId()).isEqualTo(rev.ledgerId());
        assertThat(ledgerRows(plain)).isEqualTo(2);
        assertThatThrownBy(() -> tx.execute(s -> posting.reverse(rev.ledgerId(), UUID.randomUUID(), "x"))).isInstanceOf(BusinessRuleException.class);
    }

    @Test void reversingStockThatIsAlreadyGoneIsRefused() {
        PostingResult in = post(cmd(plain, MovementKind.ADJUST_IN, "5", "KG", UUID.randomUUID(), "1"));
        post(cmd(plain, MovementKind.ADJUST_OUT, "-5", "KG", UUID.randomUUID(), "1"));
        assertThatThrownBy(() -> tx.execute(s -> posting.reverse(in.ledgerId(), UUID.randomUUID(), "x"))).isInstanceOf(BusinessRuleException.class).hasMessageContaining("Insufficient stock");
    }

    @Test void postingOutsideATransactionIsRejected() {
        assertThatThrownBy(() -> posting.post(cmd(plain, MovementKind.ADJUST_IN, "1", "KG", UUID.randomUUID(), "1"))).isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test void aFailureLaterInTheTransactionRollsBackEarlierPostings() {
        assertThatThrownBy(() -> tx.execute(s -> {
            posting.post(cmd(plain, MovementKind.ADJUST_IN, "5", "KG", UUID.randomUUID(), "1"));
            return posting.post(cmd(plain, MovementKind.ADJUST_OUT, "-10", "KG", UUID.randomUUID(), "1"));
        })).isInstanceOf(BusinessRuleException.class);
        assertThat(ledgerRows(plain)).isZero();
        assertQty(balance(plain), "0");
    }

    @Test void theItemCountsAsUsedOnceItHasLedgerEntries() {
        assertThat(usage.isUsed(plain)).isFalse();
        post(cmd(plain, MovementKind.ADJUST_IN, "1", "KG", UUID.randomUUID(), "1"));
        assertThat(usage.isUsed(plain)).isTrue();
        assertThat(usage.isUsed(boxed)).isFalse();
    }
}
