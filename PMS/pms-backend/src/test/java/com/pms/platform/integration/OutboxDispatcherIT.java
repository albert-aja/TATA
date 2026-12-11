package com.pms.platform.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.pms.support.MutableClock;
import com.pms.support.PostgresIT;
import com.pms.support.TestClockConfig;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

@Import(TestClockConfig.class)
class OutboxDispatcherIT extends PostgresIT {

    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager txm;
    @Autowired MutableClock clock;
    @Autowired ApplicationContext context;

    final List<String> calls = new ArrayList<>();
    boolean succeed = true;
    OutboxDispatcher dispatcher;
    final Instant t0 = Instant.parse("2026-06-01T00:00:00Z");

    @BeforeEach
    void setUp() {
        jdbc.update("delete from integ.delivery_log");
        jdbc.update("delete from integ.outbox_event");
        jdbc.update("delete from integ.integration_partner");
        clock.set(t0);
        calls.clear();
        succeed = true;
        OutboxSender sender = (m, partner) -> {
            calls.add(partner + ":" + m.eventId());
            return succeed ? new SendResult(true, 200, null, 5) : new SendResult(false, 503, "unavailable", 7);
        };
        dispatcher = new OutboxDispatcher(jdbc, txm, sender, clock);
    }

    private UUID partner(boolean enabled) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into integ.integration_partner(id, code, type, enabled) values (?, ?, 'TEST', ?)",
                id, "P" + id.toString().substring(0, 8), enabled);
        return id;
    }

    private UUID event(UUID partnerId) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into integ.outbox_event(event_id, event_type, event_version, aggregate_type, aggregate_id, aggregate_version,
                  correlation_id, partner_id, payload, next_attempt_at)
                values (?, 'pms.test', 1, 't', ?, 1, ?, ?, '{}'::jsonb, ?)""",
                id, UUID.randomUUID(), UUID.randomUUID(), partnerId, OffsetDateTime.ofInstant(t0, ZoneOffset.UTC));
        return id;
    }

    private String status(UUID eventId) { return jdbc.queryForObject("select status from integ.outbox_event where event_id = ?", String.class, eventId); }
    private int attempts(UUID eventId) { return jdbc.queryForObject("select attempts from integ.outbox_event where event_id = ?", Integer.class, eventId); }

    @Test void noDispatcherBeanExistsWhenIntegrationIsNotEnabled() {
        assertThat(context.getBeanNamesForType(OutboxDispatcher.class)).isEmpty();
    }

    @Test void successfulDeliveryMarksSentAndLogsTheAttempt() {
        UUID e = event(partner(true));
        assertThat(dispatcher.dispatchOnce()).isEqualTo(1);
        assertThat(status(e)).isEqualTo("SENT");
        assertThat(jdbc.queryForObject("select count(*) from integ.delivery_log l join integ.outbox_event o on o.id = l.outbox_id where o.event_id = ?", Integer.class, e)).isEqualTo(1);
    }

    @Test void disabledPartnerAndPartnerlessEventsAreNeverSent() {
        UUID disabled = event(partner(false));
        UUID partnerless = event(null);
        assertThat(dispatcher.dispatchOnce()).isZero();
        assertThat(calls).isEmpty();
        assertThat(status(disabled)).isEqualTo("PENDING");
        assertThat(status(partnerless)).isEqualTo("PENDING");
    }

    @Test void failureIsRetriedWithBackoffAndNotBeforeItIsDue() {
        succeed = false;
        UUID e = event(partner(true));
        dispatcher.dispatchOnce();
        assertThat(status(e)).isEqualTo("FAILED");
        assertThat(attempts(e)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select next_attempt_at from integ.outbox_event where event_id = ?", OffsetDateTime.class, e).toInstant())
                .isEqualTo(t0.plus(Duration.ofSeconds(30)));
        clock.set(t0.plusSeconds(10));
        assertThat(dispatcher.dispatchOnce()).isZero();
        assertThat(calls).hasSize(1);
        clock.set(t0.plusSeconds(31));
        assertThat(dispatcher.dispatchOnce()).isEqualTo(1);
        assertThat(calls).hasSize(2);
        assertThat(attempts(e)).isEqualTo(2);
    }

    @Test void afterFiveFailedAttemptsTheEventIsDeadAndNeverSelectedAgain() {
        succeed = false;
        UUID e = event(partner(true));
        for (int i = 0; i < 5; i++) {
            clock.set(t0.plus(Duration.ofHours(10L * (i + 1))));
            dispatcher.dispatchOnce();
        }
        assertThat(status(e)).isEqualTo("DEAD");
        assertThat(attempts(e)).isEqualTo(5);
        clock.set(t0.plus(Duration.ofDays(30)));
        assertThat(dispatcher.dispatchOnce()).isZero();
        assertThat(calls).hasSize(5);
    }
}
