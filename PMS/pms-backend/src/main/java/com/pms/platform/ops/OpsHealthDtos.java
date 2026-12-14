package com.pms.platform.ops;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Operational readiness, outbox backlog, and scheduled job run DTOs. */
record OutboxMetrics(
        long pendingCount,
        long failedCount,
        long deadCount,
        long sentCount) { }

record JobRunEntry(
        UUID id,
        String jobName,
        String instanceId,
        Instant startedAt,
        Instant finishedAt,
        String status,
        int itemsProcessed,
        String errorMessage) { }

record OpsHealthSummaryResponse(
        String overallStatus,
        boolean databaseUp,
        String flywayVersion,
        String flywayDescription,
        boolean storageWritable,
        String storagePath,
        OutboxMetrics outbox,
        List<JobRunEntry> recentJobs,
        Instant checkedAt) { }
