package com.pms.cost;

import com.pms.platform.jobs.JobLockHelper;
import com.pms.platform.jobs.JobRunLogger;
import com.pms.platform.jobs.JobRunResult;
import java.time.Clock;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Transitions due APPROVED cost rates, overhead rules, and standard cost revisions to EFFECTIVE
 * when {@code effective_from <= today}, superseding prior EFFECTIVE rows and appending lifecycle history.
 */
@Service
class CostEffectivityJobService {

    static final String JOB_NAME = "cost-effectivity";

    private final CostRateService rates;
    private final OverheadService overhead;
    private final StandardCostService standards;
    private final TransactionTemplate tx;
    private final JobLockHelper locks;
    private final JobRunLogger runLogger;
    private final Clock clock;

    CostEffectivityJobService(CostRateService rates, OverheadService overhead, StandardCostService standards,
                              TransactionTemplate tx, JobLockHelper locks, JobRunLogger runLogger, Clock clock) {
        this.rates = rates;
        this.overhead = overhead;
        this.standards = standards;
        this.tx = tx;
        this.locks = locks;
        this.runLogger = runLogger;
        this.clock = clock;
    }

    @Scheduled(cron = "${pms.jobs.cost-effectivity-cron:0 5 * * * *}")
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
                LocalDate today = LocalDate.now(clock);
                int count = rates.activateDue(today)
                        + overhead.activateDueRules(today)
                        + standards.activateDue(today);
                return new JobRunResult("SUCCEEDED", count);
            });
            JobRunResult res = result == null ? new JobRunResult("FAILED", 0) : result;
            runLogger.finish(logId, res.status(), res.itemsProcessed(), null);
            return res;
        } catch (RuntimeException e) {
            runLogger.finish(logId, "FAILED", 0, e.getMessage());
            throw e;
        }
    }
}
