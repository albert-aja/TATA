package com.pms.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.pms.platform.events.LotExpiredEvent;
import com.pms.platform.events.LotExpiringEvent;
import com.pms.platform.events.LowStockDetectedEvent;
import com.pms.platform.jobs.JobRunResult;
import com.pms.platform.web.BusinessRuleException;
import com.pms.support.PostgresIT;
import com.pms.support.TestDecoderConfig;
import com.pms.support.TestUsers;
import com.pms.support.TestUsers.User;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

@AutoConfigureMockMvc
@Import({TestDecoderConfig.class, ScheduledJobsIT.EventProbe.class})
class ScheduledJobsIT extends PostgresIT {

    @TestConfiguration
    static class EventProbe {
        final List<LowStockDetectedEvent> lowStock = new CopyOnWriteArrayList<>();
        final List<LotExpiringEvent> expiring = new CopyOnWriteArrayList<>();
        final List<LotExpiredEvent> expired = new CopyOnWriteArrayList<>();

        @Bean EventCollector collector() { return new EventCollector(this); }
    }

    static class EventCollector {
        private final EventProbe p;
        EventCollector(EventProbe p) { this.p = p; }
        @EventListener void on(LowStockDetectedEvent e) { p.lowStock.add(e); }
        @EventListener void on(LotExpiringEvent e) { p.expiring.add(e); }
        @EventListener void on(LotExpiredEvent e) { p.expired.add(e); }
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired InventoryPostingService posting;
    @Autowired ExpiryJobService expiryJob;
    @Autowired ReorderJobService reorderJob;
    @Autowired TransactionTemplate tx;
    @Autowired EventProbe probe;

    UUID fa, fb, whA, whB, binA, rmItem;
    User mgrA, mgrB, viewerA;

    @BeforeEach
    void fixture() {
        probe.lowStock.clear();
        probe.expiring.clear();
        probe.expired.clear();

        String tag = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID org = UUID.randomUUID(), le = UUID.randomUUID();
        jdbc.update("insert into org.organization(id, code, name) values (?, ?, 'O')", org, "OJB" + tag);
        jdbc.update("insert into org.legal_entity(id, organization_id, code, name) values (?, ?, ?, 'LE')", le, org, "LJB" + tag);
        fa = UUID.randomUUID();
        fb = UUID.randomUUID();
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'FA')", fa, org, le, "FA" + tag);
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'FB')", fb, org, le, "FB" + tag);
        whA = UUID.randomUUID();
        whB = UUID.randomUUID();
        jdbc.update("insert into org.warehouse(id, factory_id, code, name) values (?, ?, 'WA', 'WA')", whA, fa);
        jdbc.update("insert into org.warehouse(id, factory_id, code, name) values (?, ?, 'WB', 'WB')", whB, fb);
        binA = UUID.randomUUID();
        jdbc.update("insert into org.bin(id, warehouse_id, code) values (?, ?, 'B1')", binA, whA);

        rmItem = UUID.randomUUID();
        jdbc.update("insert into item.item(id, code, name, kind, base_uom, is_lot_tracked) values (?, ?, 'Steel Rod', 'RAW_MATERIAL', 'PCS', true)",
                rmItem, "RM-" + tag);
        jdbc.update("insert into item.item_factory(id, item_id, factory_id, active, reorder_point, safety_stock) values (?, ?, ?, true, 10, 5)",
                UUID.randomUUID(), rmItem, fa);

        mgrA = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fa);
        mgrB = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fb);
        viewerA = TestUsers.create(jdbc, "VIEWER", "FACTORY", fa);
    }

    @Test
    void expiryJobTransitionsExpiredLotsAndStaysConsistentWithPostingGuard() {
        Instant past = Instant.now().minus(2, ChronoUnit.DAYS);
        Instant soon = Instant.now().plus(2, ChronoUnit.DAYS);
        Instant far = Instant.now().plus(60, ChronoUnit.DAYS);

        UUID expiredLot = receipt(whA, binA, fa, "5", "LOT-EXP", past);
        UUID soonLot = receipt(whA, binA, fa, "5", "LOT-SOON", soon);
        UUID okLot = receipt(whA, binA, fa, "5", "LOT-OK", far);
        UUID quarLot = receipt(whA, binA, fa, "5", "LOT-QUAR", past);
        jdbc.update("update inv.lot set status = 'QUARANTINE' where id = ?", quarLot);

        JobRunResult first = expiryJob.runOnce();
        assertThat(first.status()).isEqualTo("SUCCEEDED");
        assertThat(jdbc.queryForObject("select status from inv.lot where id = ?", String.class, expiredLot)).isEqualTo("EXPIRED");
        assertThat(jdbc.queryForObject("select status from inv.lot where id = ?", String.class, soonLot)).isEqualTo("AVAILABLE");
        assertThat(jdbc.queryForObject("select status from inv.lot where id = ?", String.class, okLot)).isEqualTo("AVAILABLE");
        assertThat(jdbc.queryForObject("select status from inv.lot where id = ?", String.class, quarLot)).isEqualTo("QUARANTINE");

        assertThat(jdbc.queryForObject("select count(*) from audit.audit_log where action = 'LOT_EXPIRED' and entity_id = ?", Integer.class, expiredLot))
                .isEqualTo(1);
        assertThat(probe.expired).anyMatch(e -> e.lotId().equals(expiredLot));
        assertThat(probe.expiring).anyMatch(e -> e.lotId().equals(soonLot));

        // Guard in InventoryPostingService blocks issue of EXPIRED lot
        assertThatThrownBy(() -> tx.execute(s -> posting.post(new PostingCommand(
                fa, whA, binA, rmItem, InventoryClass.RAW, MovementKind.ISSUE_TO_WO,
                BigDecimal.ONE.negate(), "PCS", new LotSpec("LOT-EXP", null, null, null), null, "WORK_ORDER", UUID.randomUUID(), "1", UUID.randomUUID(), null))))
                .isInstanceOf(BusinessRuleException.class)
                .extracting("code").isEqualTo("LOT_EXPIRED");

        // Second run is idempotent (lot is already EXPIRED, no duplicate LOT_EXPIRED audit)
        expiryJob.runOnce();
        assertThat(jdbc.queryForObject("select count(*) from audit.audit_log where action = 'LOT_EXPIRED' and entity_id = ?", Integer.class, expiredLot))
                .isEqualTo(1);
    }

    @Test
    void reorderJobEvaluatesAvailableStockResolvesWhenReplenishedAndExposesScopedApi() throws Exception {
        // On hand = 15, reserved = 8 => available = 7 <= reorderPoint 10 -> OPEN signal
        receipt(whA, binA, fa, "15", "LOT-R1", Instant.now().plus(30, ChronoUnit.DAYS));
        jdbc.update("""
                update inv.stock_balance set qty_reserved = 8
                 where factory_id = ? and warehouse_id = ? and item_id = ?""", fa, whA, rmItem);

        JobRunResult run1 = reorderJob.runOnce();
        assertThat(run1.status()).isEqualTo("SUCCEEDED");
        assertThat(probe.lowStock).anyMatch(e -> e.itemId().equals(rmItem) && e.availableQty().compareTo(BigDecimal.valueOf(7)) == 0);

        String sigId = jdbc.queryForObject(
                "select id::text from inv.replenishment_signal where factory_id = ? and item_id = ? and status = 'OPEN'",
                String.class, fa, rmItem);

        // API pagination + factory scope matrix
        mvc.perform(get("/api/v1/replenishment-signals").param("page", "0").param("size", "10").header("Authorization", viewerA.bearer()))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Total-Count", "1"))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].availableQty").value(7))
                .andExpect(jsonPath("$[0].status").value("OPEN"));

        mvc.perform(get("/api/v1/replenishment-signals").header("Authorization", mgrB.bearer()))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Total-Count", "0"))
                .andExpect(jsonPath("$", hasSize(0)));

        // Viewer forbidden to acknowledge, mgrB 404, mgrA succeeds
        mvc.perform(post("/api/v1/replenishment-signals/" + sigId + "/acknowledge").header("Authorization", viewerA.bearer()))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/replenishment-signals/" + sigId + "/acknowledge").header("Authorization", mgrB.bearer()))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/replenishment-signals/" + sigId + "/acknowledge").header("Authorization", mgrA.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACKNOWLEDGED"));

        // Replenish stock -> available > 10 -> next run resolves the signal
        receipt(whA, binA, fa, "10", "LOT-R2", Instant.now().plus(30, ChronoUnit.DAYS));
        reorderJob.runOnce();
        assertThat(jdbc.queryForObject("select status from inv.replenishment_signal where id = ?::uuid", String.class, sigId))
                .isEqualTo("RESOLVED");
    }

    @Test
    void advisoryLockSkipsConcurrentInstanceAndLogsSkipped() throws Exception {
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        var exec = Executors.newSingleThreadExecutor();
        Future<?> holder = exec.submit(() -> tx.executeWithoutResult(status -> {
            Boolean ok = jdbc.queryForObject("select pg_try_advisory_xact_lock(hashtextextended(?, 0))", Boolean.class, "job:lot-expiry");
            assertThat(ok).isTrue();
            locked.countDown();
            try {
                release.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }));

        assertThat(locked.await(5, TimeUnit.SECONDS)).isTrue();
        JobRunResult skipped = expiryJob.runOnce();
        assertThat(skipped.status()).isEqualTo("SKIPPED");
        assertThat(jdbc.queryForObject("select count(*) from platform.job_run_log where job_name = 'lot-expiry' and status = 'SKIPPED'", Integer.class))
                .isGreaterThanOrEqualTo(1);

        release.countDown();
        holder.get(5, TimeUnit.SECONDS);
        exec.shutdown();
    }

    private UUID receipt(UUID wh, UUID bin, UUID factoryId, String qty, String lotNo, Instant expiresAt) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("sys", "n/a"));
        try {
            return tx.execute(s -> posting.post(new PostingCommand(
                    factoryId, wh, bin, rmItem, InventoryClass.RAW, MovementKind.RECEIPT,
                    new BigDecimal(qty), "PCS", new LotSpec(lotNo, null, null, expiresAt),
                    null, "JOB_FIXTURE", UUID.randomUUID(), "1", UUID.randomUUID(), null)).lotId());
        } finally {
            SecurityContextHolder.clearContext();
        }
    }
}
