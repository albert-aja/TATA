package com.pms.platform.jobs;

import java.net.InetAddress;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Persists scheduled job execution logs independently of the job's own transaction rollback. */
@Service
public class JobRunLogger {

    private final JdbcTemplate jdbc;
    private final String instanceId = resolveInstanceId();

    public JobRunLogger(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public UUID start(String jobName) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into platform.job_run_log(id, job_name, instance_id, status)
                values (?, ?, ?, 'RUNNING')""", id, jobName, instanceId);
        return id;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void finish(UUID logId, String status, int itemsProcessed, String errorMessage) {
        String truncated = errorMessage == null ? null : (errorMessage.length() > 500 ? errorMessage.substring(0, 500) : errorMessage);
        jdbc.update("""
                update platform.job_run_log
                   set finished_at = now(), status = ?, items_processed = ?, error_message = ?
                 where id = ?""", status, Math.max(0, itemsProcessed), truncated, logId);
    }

    private static String resolveInstanceId() {
        try {
            return InetAddress.getLocalHost().getHostName() + "-" + ProcessHandle.current().pid();
        } catch (Exception e) {
            return "pms-" + ProcessHandle.current().pid();
        }
    }
}
