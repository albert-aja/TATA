package com.pms.platform.idempotency;

import com.pms.platform.jobs.JobLockHelper;
import com.pms.platform.jobs.JobRunLogger;
import java.util.UUID;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Nightly purge of expired {@code platform.idempotency_key} records (>90 days old, doc 08 §1.5). */
@Service
class IdempotencyPurgeJob {

    static final String JOB_NAME = "idempotency-purge";

    private final IdempotencyService idempotency;
    private final TransactionTemplate tx;
    private final JobLockHelper locks;
    private final JobRunLogger runLogger;

    IdempotencyPurgeJob(IdempotencyService idempotency, TransactionTemplate tx,
                        JobLockHelper locks, JobRunLogger runLogger) {
        this.idempotency = idempotency;
        this.tx = tx;
        this.locks = locks;
        this.runLogger = runLogger;
    }

    @Scheduled(cron = "${pms.jobs.idempotency-purge-cron:0 15 2 * * *}")
    public int run() {
        Integer deleted = tx.execute(status -> {
            if (!locks.tryAcquire(JOB_NAME)) {
                return null;
            }
            UUID logId = runLogger.start(JOB_NAME);
            try {
                int count = idempotency.purgeExpired();
                runLogger.finish(logId, "COMPLETED", count, null);
                return count;
            } catch (RuntimeException ex) {
                runLogger.finish(logId, "FAILED", 0, ex.getMessage());
                throw ex;
            }
        });
        return deleted == null ? 0 : deleted;
    }
}
