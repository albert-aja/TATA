package com.pms.platform.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.pms.support.PostgresIT;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class InboxServiceIT extends PostgresIT {

    @Autowired InboxService inbox;
    @Autowired JdbcTemplate jdbc;

    private int rows(UUID id) {
        return jdbc.queryForObject("select count(*) from integ.inbox_event where event_id = ?", Integer.class, id);
    }

    @Test void firstDeliveryRunsHandlerAndReplayDoesNot() {
        UUID id = UUID.randomUUID();
        AtomicInteger runs = new AtomicInteger();
        assertThat(inbox.processOnce(id, null, "sms.goods.received", runs::incrementAndGet)).isTrue();
        assertThat(inbox.processOnce(id, null, "sms.goods.received", runs::incrementAndGet)).isFalse();
        assertThat(runs.get()).isEqualTo(1);
        assertThat(rows(id)).isEqualTo(1);
    }

    @Test void failingHandlerLeavesNoInboxRowSoARetryCanSucceed() {
        UUID id = UUID.randomUUID();
        assertThatThrownBy(() -> inbox.processOnce(id, null, "x", () -> { throw new IllegalStateException("handler failed"); }))
                .isInstanceOf(IllegalStateException.class);
        assertThat(rows(id)).isZero();
        AtomicInteger runs = new AtomicInteger();
        assertThat(inbox.processOnce(id, null, "x", runs::incrementAndGet)).isTrue();
        assertThat(runs.get()).isEqualTo(1);
    }

    @Test void differentEventIdsAreIndependent() {
        AtomicInteger runs = new AtomicInteger();
        inbox.processOnce(UUID.randomUUID(), null, "x", runs::incrementAndGet);
        inbox.processOnce(UUID.randomUUID(), null, "x", runs::incrementAndGet);
        assertThat(runs.get()).isEqualTo(2);
    }
}
