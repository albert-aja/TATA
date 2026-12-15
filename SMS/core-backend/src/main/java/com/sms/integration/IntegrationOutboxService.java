package com.sms.integration;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sms.common.web.ConflictException;
import com.sms.common.web.NotFoundException;
import com.sms.integration.IntegrationDtos.IntegrationHealthResponse;
import com.sms.integration.IntegrationDtos.OutboxEventResponse;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Enqueues integration facts inside caller DB transactions and supports operator dead-letter replay.
 */
@Service
@RequiredArgsConstructor
public class IntegrationOutboxService {

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    @Autowired(required = false)
    private IntegrationProperties integrationProperties;

    @Transactional
    public UUID enqueue(String partnerCode,
                        String eventType,
                        int eventVersion,
                        String aggregateType,
                        UUID aggregateId,
                        int aggregateVersion,
                        UUID correlationId,
                        Object payload) {
        String payloadJson;
        try {
            payloadJson = objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize integration payload for " + eventType, e);
        }
        UUID eventId = UUID.randomUUID();
        jdbc.update("""
                insert into integration_outbox_event (
                    event_id, partner_code, event_type, event_version,
                    aggregate_type, aggregate_id, aggregate_version,
                    correlation_id, payload, status, next_attempt_at
                ) values (?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, 'PENDING', now())""",
                eventId, partnerCode, eventType, eventVersion,
                aggregateType, aggregateId, aggregateVersion,
                correlationId, payloadJson);
        return eventId;
    }

    @Transactional(readOnly = true)
    public List<OutboxEventResponse> listEvents(String status, int limit) {
        int clamped = Math.max(1, Math.min(limit, 200));
        return jdbc.query("""
                select id, event_id, partner_code, event_type, event_version,
                       aggregate_type, aggregate_id, status, attempts,
                       next_attempt_at, last_error, sent_at, created_at
                  from integration_outbox_event
                 where (? is null or status = ?)
                 order by created_at desc
                 limit ?""",
                (rs, rowNum) -> new OutboxEventResponse(
                        UUID.fromString(rs.getString("id")),
                        UUID.fromString(rs.getString("event_id")),
                        rs.getString("partner_code"),
                        rs.getString("event_type"),
                        rs.getInt("event_version"),
                        rs.getString("aggregate_type"),
                        UUID.fromString(rs.getString("aggregate_id")),
                        rs.getString("status"),
                        rs.getInt("attempts"),
                        toInstant(rs.getTimestamp("next_attempt_at")),
                        rs.getString("last_error"),
                        toInstant(rs.getTimestamp("sent_at")),
                        toInstant(rs.getTimestamp("created_at"))),
                status, status, clamped);
    }

    @Transactional
    public OutboxEventResponse replay(UUID outboxId) {
        String currentStatus;
        try {
            currentStatus = jdbc.queryForObject(
                    "select status from integration_outbox_event where id = ? for update",
                    String.class,
                    outboxId);
        } catch (EmptyResultDataAccessException e) {
            throw new NotFoundException("Outbox event not found: " + outboxId);
        }
        if (currentStatus == null || !Set.of("FAILED", "DEAD").contains(currentStatus)) {
            throw new ConflictException(
                    "Only FAILED or DEAD outbox events can be replayed (current status: " + currentStatus + ")");
        }
        jdbc.update("""
                update integration_outbox_event
                   set status = 'PENDING',
                       attempts = 0,
                       next_attempt_at = now(),
                       last_error = null
                 where id = ?""", outboxId);
        return jdbc.queryForObject("""
                select id, event_id, partner_code, event_type, event_version,
                       aggregate_type, aggregate_id, status, attempts,
                       next_attempt_at, last_error, sent_at, created_at
                  from integration_outbox_event
                 where id = ?""",
                (rs, rowNum) -> new OutboxEventResponse(
                        UUID.fromString(rs.getString("id")),
                        UUID.fromString(rs.getString("event_id")),
                        rs.getString("partner_code"),
                        rs.getString("event_type"),
                        rs.getInt("event_version"),
                        rs.getString("aggregate_type"),
                        UUID.fromString(rs.getString("aggregate_id")),
                        rs.getString("status"),
                        rs.getInt("attempts"),
                        toInstant(rs.getTimestamp("next_attempt_at")),
                        rs.getString("last_error"),
                        toInstant(rs.getTimestamp("sent_at")),
                        toInstant(rs.getTimestamp("created_at"))),
                outboxId);
    }

    @Transactional(readOnly = true)
    public IntegrationHealthResponse getHealthSummary() {
        boolean enabled = integrationProperties != null && integrationProperties.enabled();
        long pending = countOutboxByStatus("PENDING");
        long failed = countOutboxByStatus("FAILED");
        long dead = countOutboxByStatus("DEAD");
        long sent = countOutboxByStatus("SENT");
        long openCostAlerts = 0L;
        try {
            Long alerts = jdbc.queryForObject(
                    "select count(*) from mfg_cost_reconciliation_alert where status = 'OPEN'",
                    Long.class);
            openCostAlerts = alerts == null ? 0L : alerts;
        } catch (Exception ignored) {
            openCostAlerts = 0L;
        }
        String overall = (dead > 0 || openCostAlerts > 0) ? "DEGRADED" : "HEALTHY";
        return new IntegrationHealthResponse(enabled, pending, failed, dead, sent, openCostAlerts, overall);
    }

    private long countOutboxByStatus(String status) {
        Long cnt = jdbc.queryForObject(
                "select count(*) from integration_outbox_event where status = ?",
                Long.class,
                status);
        return cnt == null ? 0L : cnt;
    }

    private static Instant toInstant(Timestamp ts) {
        return ts == null ? null : ts.toInstant();
    }
}
