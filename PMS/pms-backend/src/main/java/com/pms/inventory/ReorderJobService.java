package com.pms.inventory;

import com.pms.item.ItemQuery;
import com.pms.item.ItemQuery.ReorderTarget;
import com.pms.platform.events.LowStockDetectedEvent;
import com.pms.platform.jobs.JobLockHelper;
import com.pms.platform.jobs.JobRunLogger;
import com.pms.platform.jobs.JobRunResult;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Evaluates item reorder points per factory against net available stock ({@code qty_on_hand - qty_reserved})
 * and manages {@code inv.replenishment_signal} records idempotently under a Postgres advisory lock.
 */
@Service
class ReorderJobService {

    static final String JOB_NAME = "reorder-evaluation";

    private final ItemQuery items;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final JobLockHelper locks;
    private final JobRunLogger runLogger;
    private final ApplicationEventPublisher events;

    ReorderJobService(ItemQuery items, JdbcTemplate jdbc, TransactionTemplate tx,
                      JobLockHelper locks, JobRunLogger runLogger, ApplicationEventPublisher events) {
        this.items = items;
        this.jdbc = jdbc;
        this.tx = tx;
        this.locks = locks;
        this.runLogger = runLogger;
        this.events = events;
    }

    @Scheduled(cron = "${pms.jobs.reorder-cron:0 */30 * * * *}")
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
                List<ReorderTarget> targets = items.activeReorderTargets();
                int signalsTouched = 0;
                for (ReorderTarget target : targets) {
                    if (evaluateTarget(target)) {
                        signalsTouched++;
                    }
                }
                return new JobRunResult("SUCCEEDED", signalsTouched);
            });
            JobRunResult res = result == null ? new JobRunResult("FAILED", 0) : result;
            runLogger.finish(logId, res.status(), res.itemsProcessed(), null);
            return res;
        } catch (RuntimeException e) {
            runLogger.finish(logId, "FAILED", 0, e.getMessage());
            throw e;
        }
    }

    private boolean evaluateTarget(ReorderTarget t) {
        Map<String, Object> totals = jdbc.queryForMap("""
                select coalesce(sum(qty_on_hand), 0) on_hand,
                       coalesce(sum(qty_reserved), 0) reserved
                  from inv.stock_balance
                 where factory_id = ?
                   and item_id = ?
                   and inventory_class in ('RAW', 'FG', 'PACKAGING')""",
                t.factoryId(), t.itemId());
        BigDecimal onHand = (BigDecimal) totals.get("on_hand");
        BigDecimal reserved = (BigDecimal) totals.get("reserved");
        BigDecimal available = onHand.subtract(reserved).max(BigDecimal.ZERO);

        if (shouldTrigger(available, t.reorderPoint())) {
            BigDecimal suggested = computeSuggestedQty(t.reorderPoint(), t.safetyStock(), available);
            UUID signalId = jdbc.queryForObject("""
                    insert into inv.replenishment_signal(
                        factory_id, item_id, item_code, item_name, base_uom,
                        on_hand_qty, reserved_qty, available_qty, reorder_point, safety_stock, suggested_qty, status)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'OPEN')
                    on conflict (factory_id, item_id) where status in ('OPEN', 'ACKNOWLEDGED')
                    do update set item_code = excluded.item_code,
                                  item_name = excluded.item_name,
                                  base_uom = excluded.base_uom,
                                  on_hand_qty = excluded.on_hand_qty,
                                  reserved_qty = excluded.reserved_qty,
                                  available_qty = excluded.available_qty,
                                  reorder_point = excluded.reorder_point,
                                  safety_stock = excluded.safety_stock,
                                  suggested_qty = excluded.suggested_qty,
                                  updated_at = now()
                    returning id""",
                    UUID.class,
                    t.factoryId(), t.itemId(), t.itemCode(), t.itemName(), t.baseUom(),
                    onHand, reserved, available, t.reorderPoint(), t.safetyStock(), suggested);
            events.publishEvent(new LowStockDetectedEvent(
                    signalId, t.factoryId(), t.itemId(), t.itemCode(), t.itemName(),
                    t.baseUom(), available, t.reorderPoint(), suggested));
            return true;
        }

        int resolved = jdbc.update("""
                update inv.replenishment_signal
                   set status = 'RESOLVED', resolved_at = now(), updated_at = now()
                 where factory_id = ? and item_id = ? and status in ('OPEN', 'ACKNOWLEDGED')""",
                t.factoryId(), t.itemId());
        return resolved > 0;
    }

    static boolean shouldTrigger(BigDecimal availableQty, BigDecimal reorderPoint) {
        return availableQty.compareTo(reorderPoint) <= 0;
    }

    static BigDecimal computeSuggestedQty(BigDecimal reorderPoint, BigDecimal safetyStock, BigDecimal availableQty) {
        BigDecimal target = (safetyStock != null && safetyStock.compareTo(BigDecimal.ZERO) > 0)
                ? reorderPoint.add(safetyStock)
                : reorderPoint.multiply(BigDecimal.valueOf(2));
        BigDecimal deficit = target.subtract(availableQty.max(BigDecimal.ZERO));
        return deficit.compareTo(BigDecimal.ONE) < 0 ? BigDecimal.ONE : deficit;
    }
}
