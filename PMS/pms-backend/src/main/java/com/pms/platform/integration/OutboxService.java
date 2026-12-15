package com.pms.platform.integration;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Transactional outbox: event rows commit or roll back with the business transaction.
 * When partnerId is null and no enabled partners exist, stores a single unrouted row (dormant standalone mode).
 * When enabled partners exist and partnerId is null, fans out one row per enabled partner.
 */
@Service
public class OutboxService {

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public OutboxService(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void publish(OutboxMessage m) {
        OffsetDateTime nextAttempt = OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        if (m.partnerId() != null) {
            insertRow(m.eventId(), m, m.partnerId(), nextAttempt);
            return;
        }
        List<UUID> enabledPartners = jdbc.queryForList(
                "select id from integ.integration_partner where enabled = true order by code",
                UUID.class);
        if (enabledPartners.isEmpty()) {
            insertRow(m.eventId(), m, null, nextAttempt);
            return;
        }
        for (int i = 0; i < enabledPartners.size(); i++) {
            UUID partnerId = enabledPartners.get(i);
            UUID eventId = (i == 0)
                    ? m.eventId()
                    : UUID.nameUUIDFromBytes((m.eventId() + ":" + partnerId).getBytes(StandardCharsets.UTF_8));
            insertRow(eventId, m, partnerId, nextAttempt);
        }
    }

    private void insertRow(UUID eventId, OutboxMessage m, UUID partnerId, OffsetDateTime nextAttempt) {
        jdbc.update("""
                insert into integ.outbox_event(event_id, event_type, event_version, aggregate_type, aggregate_id,
                    aggregate_version, correlation_id, partner_id, payload, next_attempt_at)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?)""",
                eventId, m.eventType(), m.eventVersion(), m.aggregateType(), m.aggregateId(),
                m.aggregateVersion(), m.correlationId(), partnerId, m.payloadJson(), nextAttempt);
    }
}
