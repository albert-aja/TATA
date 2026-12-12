package com.pms.platform.jobs;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Transaction-scoped Postgres advisory try-lock so only one instance executes a scheduled job at a time. */
@Component
public class JobLockHelper {

    private final JdbcTemplate jdbc;

    public JobLockHelper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Must be called inside a database transaction; lock releases automatically at commit or rollback. */
    public boolean tryAcquire(String jobName) {
        Boolean acquired = jdbc.queryForObject("select pg_try_advisory_xact_lock(hashtextextended(?, 0))",
                Boolean.class, "job:" + jobName);
        return Boolean.TRUE.equals(acquired);
    }
}
