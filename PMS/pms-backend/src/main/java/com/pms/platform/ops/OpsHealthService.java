package com.pms.platform.ops;

import com.pms.platform.scope.ScopeGuard;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Aggregates database, Flyway schema, attachment storage, outbox, and scheduled job health. */
@Service
class OpsHealthService {

    private static final String OPS_VIEW = "OPS_VIEW";

    record ProbeSnapshot(boolean databaseUp, boolean storageWritable, long pendingOutbox, long deadOutbox) { }

    private final JdbcTemplate jdbc;
    private final ScopeGuard scope;
    private final Clock clock;
    private final String storageDir;

    OpsHealthService(JdbcTemplate jdbc,
                     ScopeGuard scope,
                     Clock clock,
                     @Value("${pms.storage.local-dir:${java.io.tmpdir}/pms-attachments}") String storageDir) {
        this.jdbc = jdbc;
        this.scope = scope;
        this.clock = clock;
        this.storageDir = storageDir;
    }

    @Transactional(readOnly = true)
    OpsHealthSummaryResponse summary() {
        if (!scope.current().isOrgWide(OPS_VIEW)) {
            throw new AccessDeniedException("Org-wide OPS_VIEW permission is required");
        }
        boolean dbUp = isDatabaseUp();
        boolean writable = isStorageWritable();
        String flywayVersion = null;
        String flywayDesc = null;
        OutboxMetrics outbox = new OutboxMetrics(0, 0, 0, 0);
        List<JobRunEntry> jobs = List.of();

        if (dbUp) {
            List<Map<String, Object>> flyway = jdbc.queryForList("""
                    select version, description
                      from public.flyway_schema_history
                     where success = true and version is not null
                     order by installed_rank desc
                     limit 1""");
            if (!flyway.isEmpty()) {
                flywayVersion = (String) flyway.get(0).get("version");
                flywayDesc = (String) flyway.get(0).get("description");
            }
            outbox = readOutboxMetrics();
            jobs = jdbc.query("""
                    select id, job_name, instance_id, started_at, finished_at, status, items_processed, error_message
                      from platform.job_run_log
                     order by started_at desc
                     limit 20""",
                    (rs, n) -> new JobRunEntry(
                            rs.getObject("id", UUID.class),
                            rs.getString("job_name"),
                            rs.getString("instance_id"),
                            instant(rs.getTimestamp("started_at")),
                            instant(rs.getTimestamp("finished_at")),
                            rs.getString("status"),
                            rs.getInt("items_processed"),
                            rs.getString("error_message")));
        }

        String overall = deriveOverallStatus(dbUp, writable, outbox.deadCount(), jobs);
        return new OpsHealthSummaryResponse(
                overall, dbUp, flywayVersion, flywayDesc, writable, storageDir,
                outbox, jobs, Instant.now(clock));
    }

    ProbeSnapshot probe() {
        boolean dbUp = isDatabaseUp();
        boolean writable = isStorageWritable();
        long pending = 0;
        long dead = 0;
        if (dbUp) {
            OutboxMetrics m = readOutboxMetrics();
            pending = m.pendingCount();
            dead = m.deadCount();
        }
        return new ProbeSnapshot(dbUp, writable, pending, dead);
    }

    static String deriveOverallStatus(boolean dbUp, boolean storageWritable, long deadOutboxCount, List<JobRunEntry> recentJobs) {
        if (!dbUp) {
            return "DOWN";
        }
        if (!storageWritable || deadOutboxCount > 0 || anyLatestJobFailed(recentJobs)) {
            return "DEGRADED";
        }
        return "HEALTHY";
    }

    private static boolean anyLatestJobFailed(List<JobRunEntry> recentJobs) {
        if (recentJobs == null || recentJobs.isEmpty()) {
            return false;
        }
        Set<String> seenJobs = new LinkedHashSet<>();
        for (JobRunEntry entry : recentJobs) {
            if (seenJobs.add(entry.jobName()) && "FAILED".equals(entry.status())) {
                return true;
            }
        }
        return false;
    }

    private boolean isDatabaseUp() {
        try {
            Integer one = jdbc.queryForObject("select 1", Integer.class);
            return one != null && one == 1;
        } catch (Exception e) {
            return false;
        }
    }

    private boolean isStorageWritable() {
        try {
            Path dir = Path.of(storageDir);
            Files.createDirectories(dir);
            return Files.isDirectory(dir) && Files.isWritable(dir);
        } catch (Exception e) {
            return false;
        }
    }

    private OutboxMetrics readOutboxMetrics() {
        Map<String, Long> counts = new HashMap<>();
        jdbc.query("select status, count(*) as cnt from integ.outbox_event group by status", rs -> {
            counts.put(rs.getString("status"), rs.getLong("cnt"));
        });
        return new OutboxMetrics(
                counts.getOrDefault("PENDING", 0L),
                counts.getOrDefault("FAILED", 0L),
                counts.getOrDefault("DEAD", 0L),
                counts.getOrDefault("SENT", 0L));
    }

    private static Instant instant(Timestamp ts) {
        return ts == null ? null : ts.toInstant();
    }
}
