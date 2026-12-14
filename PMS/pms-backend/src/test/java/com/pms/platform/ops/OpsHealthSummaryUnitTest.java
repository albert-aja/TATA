package com.pms.platform.ops;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class OpsHealthSummaryUnitTest {

    @Test
    void derivesHealthyDegradedAndDownStatesAccurately() {
        JobRunEntry okJob = new JobRunEntry(
                UUID.randomUUID(), "EXPIRY", "host-1", Instant.now(), Instant.now(), "SUCCEEDED", 3, null);
        JobRunEntry failedJob = new JobRunEntry(
                UUID.randomUUID(), "REORDER", "host-1", Instant.now(), Instant.now(), "FAILED", 0, "timeout");
        JobRunEntry oldFailedThenRecovered = new JobRunEntry(
                UUID.randomUUID(), "EXPIRY", "host-1", Instant.now().minusSeconds(60), Instant.now(), "FAILED", 0, "old");

        assertThat(OpsHealthService.deriveOverallStatus(false, true, 0, List.of())).isEqualTo("DOWN");
        assertThat(OpsHealthService.deriveOverallStatus(true, false, 0, List.of())).isEqualTo("DEGRADED");
        assertThat(OpsHealthService.deriveOverallStatus(true, true, 2, List.of())).isEqualTo("DEGRADED");
        assertThat(OpsHealthService.deriveOverallStatus(true, true, 0, List.of(failedJob))).isEqualTo("DEGRADED");
        // Latest EXPIRY run succeeded -> healthy even if older run failed
        assertThat(OpsHealthService.deriveOverallStatus(true, true, 0, List.of(okJob, oldFailedThenRecovered)))
                .isEqualTo("HEALTHY");
    }
}
