package com.pms.platform.numbering;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.pms.support.MutableClock;
import com.pms.support.PostgresIT;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Import(NumberingServiceIT.ClockConfig.class)
class NumberingServiceIT extends PostgresIT {

    @TestConfiguration
    static class ClockConfig {
        @Bean @Primary
        MutableClock testClock() { return new MutableClock(Instant.parse("2026-06-01T00:00:00Z")); }
    }

    @Autowired NumberingService numbering;
    @Autowired MutableClock clock;
    @Autowired PlatformTransactionManager txm;

    TransactionTemplate tx;
    UUID scope;

    @BeforeEach
    void setUp() {
        tx = new TransactionTemplate(txm);
        scope = UUID.randomUUID();
        clock.set(Instant.parse("2026-06-01T00:00:00Z"));
    }

    private String next(UUID scopeId, String code, String type) {
        return tx.execute(s -> numbering.next(scopeId, code, type, java.time.ZoneOffset.UTC));
    }

    @Test void numbersCarryTypeScopeMonthYearAndRunningNumber() {
        assertThat(next(scope, "F1", "WO")).isEqualTo("WO/F1/06/2026/0001");
        assertThat(next(scope, "F1", "WO")).isEqualTo("WO/F1/06/2026/0002");
    }

    @Test void monthChangesInTheNumberButTheCountContinuesThroughTheYear() {
        next(scope, "F1", "WO");
        next(scope, "F1", "WO");
        clock.set(Instant.parse("2026-07-15T10:00:00Z"));
        assertThat(next(scope, "F1", "WO")).isEqualTo("WO/F1/07/2026/0003");
    }

    @Test void yearRolloverRestartsTheCount() {
        next(scope, "F1", "WO");
        clock.set(Instant.parse("2027-01-02T00:00:00Z"));
        assertThat(next(scope, "F1", "WO")).isEqualTo("WO/F1/01/2027/0001");
    }

    @Test void sequencesAreIndependentPerDocTypeAndPerScope() {
        next(scope, "F1", "WO");
        assertThat(next(scope, "F1", "GR")).isEqualTo("GR/F1/06/2026/0001");
        assertThat(next(UUID.randomUUID(), "F2", "WO")).isEqualTo("WO/F2/06/2026/0001");
    }

    @Test void callingOutsideATransactionIsRejected() {
        assertThatThrownBy(() -> numbering.next(scope, "F1", "WO", java.time.ZoneOffset.UTC)).isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test void rolledBackTransactionDoesNotConsumeANumber() {
        assertThatThrownBy(() -> tx.execute(s -> {
            numbering.next(scope, "F1", "WO", java.time.ZoneOffset.UTC);
            throw new IllegalStateException("boom");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(next(scope, "F1", "WO")).isEqualTo("WO/F1/06/2026/0001");
    }

    @Test void concurrentCallersNeverGetDuplicates() throws Exception {
        int threads = 16, perThread = 25;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        List<Future<List<String>>> futures = new ArrayList<>();
        for (int t = 0; t < threads; t++) {
            Callable<List<String>> job = () -> {
                List<String> out = new ArrayList<>();
                for (int i = 0; i < perThread; i++) out.add(next(scope, "F1", "WO"));
                return out;
            };
            futures.add(pool.submit(job));
        }
        Set<String> all = new TreeSet<>();
        int total = 0;
        for (Future<List<String>> f : futures) {
            List<String> r = f.get();
            total += r.size();
            all.addAll(r);
        }
        pool.shutdown();
        assertThat(total).isEqualTo(400);
        assertThat(all).hasSize(400);
        assertThat(all.iterator().next()).isEqualTo("WO/F1/06/2026/0001");
        assertThat(((TreeSet<String>) all).last()).isEqualTo("WO/F1/06/2026/0400");
    }

    @Test void dateIsTakenInTheGivenTimeZoneNotUtc() {
        // 20:00 UTC on 31 Dec is already 03:00 on 1 Jan in Jakarta (UTC+7)
        clock.set(Instant.parse("2026-12-31T20:00:00Z"));
        String jakarta = tx.execute(s -> numbering.next(scope, "F1", "WO", java.time.ZoneId.of("Asia/Jakarta")));
        String utc = tx.execute(s -> numbering.next(scope, "F1", "GR", java.time.ZoneOffset.UTC));
        assertThat(jakarta).isEqualTo("WO/F1/01/2027/0001");
        assertThat(utc).isEqualTo("GR/F1/12/2026/0001");
    }
}
