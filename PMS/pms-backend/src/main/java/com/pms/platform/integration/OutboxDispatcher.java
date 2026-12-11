package com.pms.platform.integration;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Delivers due outbox events to enabled partners. Exists only when pms.integration.enabled=true and an OutboxSender bean exists.
 * Rows are claimed with FOR UPDATE SKIP LOCKED so several instances never send the same event twice at once.
 */
@Component
@ConditionalOnProperty(name = "pms.integration.enabled", havingValue = "true")
public class OutboxDispatcher {

    static final int MAX_ATTEMPTS = 5;
    /** Wait before retry n (1-based failure count). The fifth failure is final (DEAD), so only four waits are used. */
    static final Duration[] BACKOFF = {Duration.ofSeconds(30), Duration.ofMinutes(2), Duration.ofMinutes(10), Duration.ofHours(1)};
    private static final int BATCH = 50;

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final OutboxSender sender;
    private final Clock clock;

    public OutboxDispatcher(JdbcTemplate jdbc, PlatformTransactionManager txm, OutboxSender sender, Clock clock) {
        this.jdbc = jdbc;
        this.tx = new TransactionTemplate(txm);
        this.sender = sender;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${pms.integration.poll-ms:5000}")
    public void poll() {
        dispatchOnce();
    }

    /** @return number of events attempted in this pass. */
    public int dispatchOnce() {
        Integer n = tx.execute(status -> {
            Instant now = clock.instant();
            List<Row> due = jdbc.query("""
                    select e.id, e.event_id, e.event_type, e.event_version, e.aggregate_type, e.aggregate_id, e.aggregate_version,
                           e.correlation_id, e.partner_id, e.payload::text as payload, e.attempts, p.code as partner_code
                      from integ.outbox_event e join integ.integration_partner p on p.id = e.partner_id
                     where e.status in ('PENDING', 'FAILED') and p.enabled and e.next_attempt_at <= ?
                     order by e.created_at limit ? for update of e skip locked""",
                    (rs, i) -> new Row(rs.getObject("id", UUID.class),
                            new OutboxMessage(rs.getObject("event_id", UUID.class), rs.getString("event_type"), rs.getInt("event_version"),
                                    rs.getString("aggregate_type"), rs.getObject("aggregate_id", UUID.class), rs.getLong("aggregate_version"),
                                    rs.getObject("correlation_id", UUID.class), rs.getObject("partner_id", UUID.class), rs.getString("payload")),
                            rs.getInt("attempts"), rs.getString("partner_code")),
                    OffsetDateTime.ofInstant(now, ZoneOffset.UTC), BATCH);
            due.forEach(r -> deliver(r, now));
            return due.size();
        });
        return n == null ? 0 : n;
    }

    private void deliver(Row r, Instant now) {
        SendResult result;
        try {
            result = sender.send(r.message(), r.partnerCode());
        } catch (RuntimeException ex) {
            result = new SendResult(false, null, String.valueOf(ex.getMessage()), 0);
        }
        int attempt = r.attempts() + 1;
        jdbc.update("""
                insert into integ.delivery_log(outbox_id, attempt_no, at, http_status, latency_ms, error, payload_sha256)
                values (?, ?, ?, ?, ?, ?, ?)""",
                r.id(), attempt, OffsetDateTime.ofInstant(now, ZoneOffset.UTC), result.httpStatus(), result.latencyMs(),
                truncate(result.error()), sha256(r.message().payloadJson()));
        if (result.success()) {
            jdbc.update("update integ.outbox_event set status = 'SENT', attempts = ?, sent_at = ?, last_error = null where id = ?",
                    attempt, OffsetDateTime.ofInstant(now, ZoneOffset.UTC), r.id());
        } else if (attempt >= MAX_ATTEMPTS) {
            jdbc.update("update integ.outbox_event set status = 'DEAD', attempts = ?, last_error = ? where id = ?",
                    attempt, truncate(result.error()), r.id());
        } else {
            Instant next = now.plus(BACKOFF[attempt - 1]);
            jdbc.update("update integ.outbox_event set status = 'FAILED', attempts = ?, last_error = ?, next_attempt_at = ? where id = ?",
                    attempt, truncate(result.error()), OffsetDateTime.ofInstant(next, ZoneOffset.UTC), r.id());
        }
    }

    private static String truncate(String s) {
        return s == null ? null : s.substring(0, Math.min(s.length(), 500));
    }

    private static String sha256(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private record Row(UUID id, OutboxMessage message, int attempts, String partnerCode) { }
}
