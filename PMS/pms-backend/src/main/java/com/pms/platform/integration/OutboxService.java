package com.pms.platform.integration;

import java.time.Clock;
import java.time.OffsetDateTime;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Transactional outbox: the event row commits or rolls back together with the business change that caused it. */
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
        jdbc.update("""
                insert into integ.outbox_event(event_id, event_type, event_version, aggregate_type, aggregate_id,
                    aggregate_version, correlation_id, partner_id, payload, next_attempt_at)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?)""",
                m.eventId(), m.eventType(), m.eventVersion(), m.aggregateType(), m.aggregateId(),
                m.aggregateVersion(), m.correlationId(), m.partnerId(), m.payloadJson(),
                OffsetDateTime.ofInstant(clock.instant(), java.time.ZoneOffset.UTC));
    }
}
