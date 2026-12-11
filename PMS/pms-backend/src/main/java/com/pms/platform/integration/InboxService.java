package com.pms.platform.integration;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Idempotent consumer: a replayed event id never runs the handler twice. */
@Service
public class InboxService {

    private final JdbcTemplate jdbc;

    public InboxService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** @return true if the handler ran, false if this event id was already processed. A handler failure rolls everything back. */
    @Transactional
    public boolean processOnce(UUID eventId, UUID partnerId, String eventType, Runnable handler) {
        int inserted = jdbc.update("""
                insert into integ.inbox_event(event_id, partner_id, event_type, processed_at)
                values (?, ?, ?, now()) on conflict (event_id) do nothing""", eventId, partnerId, eventType);
        if (inserted == 0) {
            return false;
        }
        handler.run();
        return true;
    }
}
