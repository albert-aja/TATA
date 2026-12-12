package com.pms.wo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.pms.platform.web.BusinessRuleException;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class DowntimeValidationUnitTest {

    @Test
    void computesPositiveDurationAndRejectsEndBeforeStart() {
        Instant s = Instant.parse("2026-12-12T08:00:00Z");
        Instant e = Instant.parse("2026-12-12T08:12:30Z");
        assertThat(DowntimeService.computeDurationSeconds(s, e)).isEqualTo(750L);
        assertThat(DowntimeService.computeDurationSeconds(s, s)).isEqualTo(0L);
        assertThatThrownBy(() -> DowntimeService.computeDurationSeconds(e, s))
                .isInstanceOf(BusinessRuleException.class)
                .extracting("code").isEqualTo("INVALID_DOWNTIME_END");
    }
}
