package com.pms.platform.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.pms.support.PostgresIT;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class OutboxServiceIT extends PostgresIT {

    @Autowired OutboxService outbox;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager txm;

    private OutboxMessage message(UUID eventId) {
        return new OutboxMessage(eventId, "pms.test.happened", 1, "test", UUID.randomUUID(), 3L,
                UUID.randomUUID(), null, "{\"a\":1}");
    }

    private int count(UUID eventId) {
        return jdbc.queryForObject("select count(*) from integ.outbox_event where event_id = ?", Integer.class, eventId);
    }

    @Test void publishInCommittedTransactionStoresPendingEvent() {
        UUID id = UUID.randomUUID();
        new TransactionTemplate(txm).executeWithoutResult(s -> outbox.publish(message(id)));
        assertThat(count(id)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select status from integ.outbox_event where event_id = ?", String.class, id)).isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("select payload->>'a' from integ.outbox_event where event_id = ?", String.class, id)).isEqualTo("1");
    }

    @Test void publishInFailingTransactionLeavesNoEvent() {
        UUID id = UUID.randomUUID();
        assertThatThrownBy(() -> new TransactionTemplate(txm).executeWithoutResult(s -> {
            outbox.publish(message(id));
            throw new IllegalStateException("business failure");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(count(id)).isZero();
    }

    @Test void publishOutsideTransactionIsRejected() {
        assertThatThrownBy(() -> outbox.publish(message(UUID.randomUUID()))).isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test void duplicateEventIdIsRejected() {
        UUID id = UUID.randomUUID();
        new TransactionTemplate(txm).executeWithoutResult(s -> outbox.publish(message(id)));
        assertThatThrownBy(() -> new TransactionTemplate(txm).executeWithoutResult(s -> outbox.publish(message(id))))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
