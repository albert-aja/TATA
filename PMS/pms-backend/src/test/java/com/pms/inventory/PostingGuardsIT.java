package com.pms.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.pms.platform.web.BusinessRuleException;
import com.pms.support.PostgresIT;
import com.pms.support.TestUsers;
import com.pms.support.TestUsers.User;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.support.TransactionTemplate;

class PostingGuardsIT extends PostgresIT {

    @Autowired InventoryPostingService posting;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired com.pms.platform.scope.ScopeService scopes;

    UUID fa, wh, bin, rmLot, fgShelf, fgSerialPack;
    User mgr, admin;

    @BeforeEach
    void fixture() {
        String tag = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID org = UUID.randomUUID(), le = UUID.randomUUID();
        jdbc.update("insert into org.organization(id, code, name) values (?, ?, 'O')", org, "OPG" + tag);
        jdbc.update("insert into org.legal_entity(id, organization_id, code, name) values (?, ?, ?, 'LE')", le, org, "LPG" + tag);
        fa = UUID.randomUUID();
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'F')", fa, org, le, "FPG" + tag);
        wh = UUID.randomUUID();
        jdbc.update("insert into org.warehouse(id, factory_id, code, name) values (?, ?, ?, 'W')", wh, fa, "WPG");
        bin = UUID.randomUUID();
        jdbc.update("insert into org.bin(id, warehouse_id, code) values (?, ?, 'B1')", bin, wh);

        rmLot = item("RM-" + tag, "RAW_MATERIAL", true, false, null, null);
        fgShelf = item("FG-SH-" + tag, "FINISHED_GOOD", true, false, 30, null);
        fgSerialPack = item("FG-SP-" + tag, "FINISHED_GOOD", false, true, null, "{\"assignAt\":\"PACK\",\"mode\":\"MANUAL\"}");

        mgr = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fa);
        admin = TestUsers.create(jdbc, "SUPER_ADMIN", "ORG", null);
        asUser(mgr);
    }

    private UUID item(String code, String kind, boolean lot, boolean serial, Integer shelfDays, String serialPolicy) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into item.item(id, code, name, kind, base_uom, is_lot_tracked, is_serial_tracked, shelf_life_days, serial_policy) values (?, ?, ?, ?, 'PCS', ?, ?, ?, ?::jsonb)",
                id, code, code, kind, lot, serial, shelfDays, serialPolicy);
        jdbc.update("insert into item.item_factory(id, item_id, factory_id, active) values (?, ?, ?, true)", UUID.randomUUID(), id, fa);
        return id;
    }

    private void asUser(User u) {
        var ctx = scopes.contextFor(u.profileId());
        var principal = new com.pms.platform.identity.PmsPrincipal(u.profileId(), com.pms.support.TestJwts.ISSUER, u.subject(), java.util.Set.of(), ctx);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(principal, "n/a", List.of()));
    }

    private UUID receiveLot(UUID itemId, String lotNo, Instant expiresAt, String qty) {
        return tx.execute(s -> posting.post(new PostingCommand(fa, wh, bin, itemId, InventoryClass.RAW, MovementKind.RECEIPT,
                new BigDecimal(qty), "PCS", new LotSpec(lotNo, null, null, expiresAt), null, "TEST_RCPT", UUID.randomUUID(), "1", UUID.randomUUID(), null)).lotId());
    }

    @Test
    void expiredAndQuarantinedLotsBlockOperationalIssues() {
        UUID pastLot = receiveLot(rmLot, "LOT-PAST", Instant.now().minus(1, ChronoUnit.DAYS), "10");
        UUID statusExpLot = receiveLot(rmLot, "LOT-STAT-EXP", Instant.now().plus(30, ChronoUnit.DAYS), "10");
        jdbc.update("update inv.lot set status = 'EXPIRED' where id = ?", statusExpLot);
        UUID quarLot = receiveLot(rmLot, "LOT-QUAR", Instant.now().plus(30, ChronoUnit.DAYS), "10");
        jdbc.update("update inv.lot set status = 'QUARANTINE' where id = ?", quarLot);
        UUID rejLot = receiveLot(rmLot, "LOT-REJ", Instant.now().plus(30, ChronoUnit.DAYS), "10");
        jdbc.update("update inv.lot set status = 'REJECTED' where id = ?", rejLot);

        assertThatThrownBy(() -> tx.execute(s -> posting.post(new PostingCommand(fa, wh, bin, rmLot, InventoryClass.RAW, MovementKind.ISSUE_TO_WO,
                new BigDecimal("-2"), "PCS", new LotSpec(null, pastLot, null, null), null, "WO_ISSUE", UUID.randomUUID(), "1", UUID.randomUUID(), null))))
                .isInstanceOf(BusinessRuleException.class)
                .satisfies(e -> assertThat(((BusinessRuleException) e).code()).isEqualTo("LOT_EXPIRED"));

        assertThatThrownBy(() -> tx.execute(s -> posting.post(new PostingCommand(fa, wh, bin, rmLot, InventoryClass.RAW, MovementKind.ISSUE_TO_WO,
                new BigDecimal("-2"), "PCS", new LotSpec(null, statusExpLot, null, null), null, "WO_ISSUE", UUID.randomUUID(), "1", UUID.randomUUID(), null))))
                .isInstanceOf(BusinessRuleException.class)
                .satisfies(e -> assertThat(((BusinessRuleException) e).code()).isEqualTo("LOT_EXPIRED"));

        assertThatThrownBy(() -> tx.execute(s -> posting.post(new PostingCommand(fa, wh, bin, rmLot, InventoryClass.RAW, MovementKind.ISSUE_TO_WO,
                new BigDecimal("-2"), "PCS", new LotSpec(null, quarLot, null, null), null, "WO_ISSUE", UUID.randomUUID(), "1", UUID.randomUUID(), null))))
                .isInstanceOf(BusinessRuleException.class)
                .satisfies(e -> assertThat(((BusinessRuleException) e).code()).isEqualTo("LOT_QUARANTINED"));

        assertThatThrownBy(() -> tx.execute(s -> posting.post(new PostingCommand(fa, wh, bin, rmLot, InventoryClass.RAW, MovementKind.ISSUE_TO_WO,
                new BigDecimal("-2"), "PCS", new LotSpec(null, rejLot, null, null), null, "WO_ISSUE", UUID.randomUUID(), "1", UUID.randomUUID(), null))))
                .isInstanceOf(BusinessRuleException.class)
                .satisfies(e -> assertThat(((BusinessRuleException) e).code()).isEqualTo("LOT_REJECTED"));

        // Write-offs via ADJUST_OUT stay allowed on expired and quarantined lots
        tx.executeWithoutResult(s -> posting.post(new PostingCommand(fa, wh, bin, rmLot, InventoryClass.RAW, MovementKind.ADJUST_OUT,
                new BigDecimal("-1"), "PCS", new LotSpec(null, pastLot, null, null), null, "ADJ", UUID.randomUUID(), "1", UUID.randomUUID(), null)));
        tx.executeWithoutResult(s -> posting.post(new PostingCommand(fa, wh, bin, rmLot, InventoryClass.RAW, MovementKind.ADJUST_OUT,
                new BigDecimal("-1"), "PCS", new LotSpec(null, quarLot, null, null), null, "ADJ", UUID.randomUUID(), "1", UUID.randomUUID(), null)));
    }

    @Test
    void expiredOverrideRequiresPermissionAndAuditsWhileQuarantineIsNeverOverrideable() {
        UUID pastLot = receiveLot(rmLot, "LOT-OVR", Instant.now().minus(1, ChronoUnit.DAYS), "10");
        UUID quarLot = receiveLot(rmLot, "LOT-NO-OVR", Instant.now().plus(10, ChronoUnit.DAYS), "10");
        jdbc.update("update inv.lot set status = 'QUARANTINE' where id = ?", quarLot);

        asUser(mgr);
        assertThatThrownBy(() -> tx.execute(s -> posting.post(new PostingCommand(fa, wh, bin, rmLot, InventoryClass.RAW, MovementKind.ISSUE_TO_WO,
                new BigDecimal("-1"), "PCS", new LotSpec(null, pastLot, null, null), null, "WO_ISSUE", UUID.randomUUID(), "1", UUID.randomUUID(), null, "MRB-1"))))
                .isInstanceOf(AccessDeniedException.class);

        asUser(admin);
        tx.executeWithoutResult(s -> posting.post(new PostingCommand(fa, wh, bin, rmLot, InventoryClass.RAW, MovementKind.ISSUE_TO_WO,
                new BigDecimal("-1"), "PCS", new LotSpec(null, pastLot, null, null), null, "WO_ISSUE", UUID.randomUUID(), "1", UUID.randomUUID(), null, "MRB-1")));
        assertThat(jdbc.queryForObject("select count(*) from audit.audit_log where action = 'LOT_EXPIRED_OVERRIDE' and entity_id = ?", Integer.class, pastLot)).isEqualTo(1);

        assertThatThrownBy(() -> tx.execute(s -> posting.post(new PostingCommand(fa, wh, bin, rmLot, InventoryClass.RAW, MovementKind.ISSUE_TO_WO,
                new BigDecimal("-1"), "PCS", new LotSpec(null, quarLot, null, null), null, "WO_ISSUE", UUID.randomUUID(), "1", UUID.randomUUID(), null, "MRB-1"))))
                .isInstanceOf(BusinessRuleException.class)
                .satisfies(e -> assertThat(((BusinessRuleException) e).code()).isEqualTo("LOT_QUARANTINED"));
    }

    @Test
    void outPostingRespectsReservedQtyAndProductionOutputSetsOriginAndSerialPolicy() {
        UUID lot = receiveLot(rmLot, "LOT-RES", Instant.now().plus(10, ChronoUnit.DAYS), "10");
        jdbc.update("update inv.stock_balance set qty_reserved = 7 where warehouse_id = ? and item_id = ? and lot_id = ?", wh, rmLot, lot);
        assertThatThrownBy(() -> tx.execute(s -> posting.post(new PostingCommand(fa, wh, bin, rmLot, InventoryClass.RAW, MovementKind.ISSUE_TO_WO,
                new BigDecimal("-4"), "PCS", new LotSpec(null, lot, null, null), null, "WO_ISSUE", UUID.randomUUID(), "1", UUID.randomUUID(), null))))
                .isInstanceOf(BusinessRuleException.class)
                .satisfies(e -> assertThat(((BusinessRuleException) e).code()).isEqualTo("INSUFFICIENT_STOCK"));

        // Production output creates lot with origin = PRODUCTION and computes expiry from shelfLifeDays
        UUID prodLot = tx.execute(s -> posting.post(new PostingCommand(fa, wh, bin, fgShelf, InventoryClass.FG, MovementKind.OUTPUT,
                new BigDecimal("5"), "PCS", new LotSpec("FG-OUT-1", null, null, null), null, "WO_OUTPUT", UUID.randomUUID(), "0", UUID.randomUUID(), null)).lotId());
        assertThat(jdbc.queryForObject("select origin from inv.lot where id = ?", String.class, prodLot)).isEqualTo("PRODUCTION");
        assertThat(jdbc.queryForObject("select expires_at from inv.lot where id = ?", Timestamp.class, prodLot)).isNotNull();

        // Serial policy assignAt=PACK defers serials at OUTPUT and rejects serials supplied at OUTPUT
        tx.executeWithoutResult(s -> posting.post(new PostingCommand(fa, wh, bin, fgSerialPack, InventoryClass.FG, MovementKind.OUTPUT,
                new BigDecimal("2"), "PCS", null, null, "WO_OUTPUT", UUID.randomUUID(), "0", UUID.randomUUID(), null)));
        assertThatThrownBy(() -> tx.execute(s -> posting.post(new PostingCommand(fa, wh, bin, fgSerialPack, InventoryClass.FG, MovementKind.OUTPUT,
                new BigDecimal("1"), "PCS", null, List.of("SN-1"), "WO_OUTPUT", UUID.randomUUID(), "0", UUID.randomUUID(), null))))
                .isInstanceOf(BusinessRuleException.class)
                .satisfies(e -> assertThat(((BusinessRuleException) e).code()).isEqualTo("SERIAL_POLICY_VIOLATION"));
    }
}
