package com.sms.integration;

import com.sms.integration.IntegrationOutboxSender.OutboxMessage;
import com.sms.integration.IntegrationOutboxSender.SendResult;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Periodic worker polling due SMS integration outbox events and delivering them via HMAC HTTP.
 * Enabled only when sms.integration.enabled=true.
 */
@Component
@ConditionalOnProperty(name = "sms.integration.enabled", havingValue = "true")
public class IntegrationOutboxDispatcher {

    private static final int MAX_ATTEMPTS = 8;
    private static final long[] BACKOFF_SECONDS = {30, 120, 600, 1800, 3600, 14400, 21600, 43200};

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final ObjectProvider<IntegrationOutboxSender> senderProvider;

    public IntegrationOutboxDispatcher(JdbcTemplate jdbc,
                                       TransactionTemplate tx,
                                       ObjectProvider<IntegrationOutboxSender> senderProvider) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.senderProvider = senderProvider;
    }

    @Scheduled(fixedDelayString = "${sms.integration.dispatch-interval-ms:5000}")
    public void dispatchDue() {
        IntegrationOutboxSender sender = senderProvider.getIfAvailable();
        if (sender == null) {
            return;
        }
        List<OutboxMessage> batch = tx.execute(status -> jdbc.query("""
                select id, event_id, partner_code, event_type, event_version,
                       aggregate_type, aggregate_id, aggregate_version,
                       correlation_id, payload::text as payload_json
                  from integration_outbox_event
                 where status in ('PENDING', 'FAILED')
                   and next_attempt_at <= now()
                 order by created_at
                 limit 20
                   for update skip locked""",
                (rs, rowNum) -> {
                    String corr = rs.getString("correlation_id");
                    return new OutboxMessage(
                            UUID.fromString(rs.getString("id")),
                            UUID.fromString(rs.getString("event_id")),
                            rs.getString("partner_code"),
                            rs.getString("event_type"),
                            rs.getInt("event_version"),
                            rs.getString("aggregate_type"),
                            UUID.fromString(rs.getString("aggregate_id")),
                            rs.getInt("aggregate_version"),
                            corr != null ? UUID.fromString(corr) : null,
                            rs.getString("payload_json"));
                }));

        if (batch == null || batch.isEmpty()) {
            return;
        }

        for (OutboxMessage msg : batch) {
            SendResult result = sender.send(msg);
            tx.executeWithoutResult(status -> recordAttempt(msg, result));
        }
    }

    private void recordAttempt(OutboxMessage msg, SendResult result) {
        jdbc.update("""
                insert into integration_delivery_log (
                    outbox_id, partner_code, http_status, latency_ms, error_message
                ) values (?, ?, ?, ?, ?)""",
                msg.id(), msg.partnerCode(), result.httpStatus(), result.latencyMs(), result.errorMessage());

        if (result.success()) {
            jdbc.update("""
                    update integration_outbox_event
                       set status = 'SENT',
                           attempts = attempts + 1,
                           sent_at = now(),
                           last_error = null
                     where id = ?""", msg.id());
            return;
        }

        Integer currentAttempts = jdbc.queryForObject(
                "select attempts from integration_outbox_event where id = ?",
                Integer.class, msg.id());
        int nextAttempts = (currentAttempts == null ? 0 : currentAttempts) + 1;
        boolean dead = nextAttempts >= MAX_ATTEMPTS;
        long delaySec = BACKOFF_SECONDS[Math.min(nextAttempts - 1, BACKOFF_SECONDS.length - 1)];
        Instant nextAt = Instant.now().plus(Duration.ofSeconds(delaySec));
        jdbc.update("""
                update integration_outbox_event
                   set status = ?,
                       attempts = ?,
                       next_attempt_at = ?,
                       last_error = ?
                 where id = ?""",
                dead ? "DEAD" : "FAILED",
                nextAttempts,
                Timestamp.from(nextAt),
                result.errorMessage(),
                msg.id());
    }
}
