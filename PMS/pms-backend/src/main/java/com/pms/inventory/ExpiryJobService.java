package com.pms.inventory;

import com.pms.platform.audit.AuditService;
import com.pms.platform.events.LotExpiredEvent;
import com.pms.platform.events.LotExpiringEvent;
import com.pms.platform.jobs.JobLockHelper;
import com.pms.platform.jobs.JobRunLogger;
import com.pms.platform.jobs.JobRunResult;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Periodic expiry evaluator: transitions expired AVAILABLE lots to EXPIRED (consistent with
 * {@link InventoryPostingService} issue guards), writes audit logs, and emits expiring/expired events.
 */
@Service
class ExpiryJobService {

    static final String JOB_NAME = "lot-expiry";

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final JobLockHelper locks;
    private final JobRunLogger runLogger;
    private final AuditService audit;
    private final ApplicationEventPublisher events;
    private final Clock clock;
    private final int warningDays;

    ExpiryJobService(JdbcTemplate jdbc, TransactionTemplate tx, JobLockHelper locks, JobRunLogger runLogger,
                     AuditService audit, ApplicationEventPublisher events, Clock clock,
                     @Value("${pms.jobs.expiry-warning-days:7}") int warningDays) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.locks = locks;
        this.runLogger = runLogger;
        this.audit = audit;
        this.events = events;
        this.clock = clock;
        this.warningDays = Math.max(1, warningDays);
    }

    @Scheduled(cron = "${pms.jobs.expiry-cron:0 */15 * * * *}")
    public void scheduledRun() {
        runOnce();
    }

    JobRunResult runOnce() {
        UUID logId = runLogger.start(JOB_NAME);
        try {
            JobRunResult result = tx.execute(status -> {
                if (!locks.tryAcquire(JOB_NAME)) {
                    return new JobRunResult("SKIPPED", 0);
                }
                Instant now = clock.instant();
                int expired = expireOverdueLots(now);
                int warnings = emitExpiryWarnings(now);
                return new JobRunResult("SUCCEEDED", expired + warnings);
            });
            JobRunResult res = result == null ? new JobRunResult("FAILED", 0) : result;
            runLogger.finish(logId, res.status(), res.itemsProcessed(), null);
            return res;
        } catch (RuntimeException e) {
            runLogger.finish(logId, "FAILED", 0, e.getMessage());
            throw e;
        }
    }

    private int expireOverdueLots(Instant now) {
        record LotCandidate(UUID id, UUID itemId, String itemCode, String lotNo, Instant expiresAt) { }
        List<LotCandidate> overdue = jdbc.query("""
                select l.id, l.item_id, i.code item_code, l.lot_no, l.expires_at
                  from inv.lot l
                  join item.item i on i.id = l.item_id
                 where l.status = 'AVAILABLE'
                   and l.expires_at is not null
                   and l.expires_at <= ?
                 for update of l skip locked""",
                (rs, n) -> new LotCandidate(
                        rs.getObject("id", UUID.class),
                        rs.getObject("item_id", UUID.class),
                        rs.getString("item_code"),
                        rs.getString("lot_no"),
                        rs.getTimestamp("expires_at").toInstant()),
                Timestamp.from(now));

        for (LotCandidate lot : overdue) {
            jdbc.update("update inv.lot set status = 'EXPIRED', updated_at = now(), version = version + 1 where id = ?",
                    lot.id());
            List<UUID> factories = jdbc.queryForList("""
                    select distinct factory_id
                      from inv.stock_balance
                     where lot_id = ? and qty_on_hand > 0""", UUID.class, lot.id());
            if (factories.isEmpty()) {
                audit.record("LOT_EXPIRED", "lot", lot.id(), null,
                        Map.of("status", "AVAILABLE"),
                        Map.of("status", "EXPIRED", "lotNo", lot.lotNo(), "expiresAt", lot.expiresAt().toString()));
            } else {
                for (UUID factoryId : factories) {
                    audit.record("LOT_EXPIRED", "lot", lot.id(), factoryId,
                            Map.of("status", "AVAILABLE"),
                            Map.of("status", "EXPIRED", "lotNo", lot.lotNo(), "expiresAt", lot.expiresAt().toString()));
                    events.publishEvent(new LotExpiredEvent(
                            lot.id(), factoryId, lot.itemId(), lot.itemCode(), lot.lotNo(), lot.expiresAt()));
                }
            }
        }
        return overdue.size();
    }

    private int emitExpiryWarnings(Instant now) {
        Instant horizon = now.plus(warningDays, ChronoUnit.DAYS);
        List<LotExpiringEvent> warnings = jdbc.query("""
                select distinct l.id lot_id, sb.factory_id, l.item_id, i.code item_code, l.lot_no, l.expires_at
                  from inv.lot l
                  join inv.stock_balance sb on sb.lot_id = l.id
                  join item.item i on i.id = l.item_id
                 where l.status = 'AVAILABLE'
                   and l.expires_at is not null
                   and l.expires_at > ?
                   and l.expires_at <= ?
                   and sb.qty_on_hand > 0
                   and sb.inventory_class not in ('SCRAP', 'REJECTED')""",
                (rs, n) -> new LotExpiringEvent(
                        rs.getObject("lot_id", UUID.class),
                        rs.getObject("factory_id", UUID.class),
                        rs.getObject("item_id", UUID.class),
                        rs.getString("item_code"),
                        rs.getString("lot_no"),
                        rs.getTimestamp("expires_at").toInstant()),
                Timestamp.from(now), Timestamp.from(horizon));
        for (LotExpiringEvent ev : warnings) {
            events.publishEvent(ev);
        }
        return warnings.size();
    }
}
