package com.pms.org;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.pms.platform.web.BusinessRuleException;
import java.time.LocalTime;
import org.junit.jupiter.api.Test;

class ShiftScheduleUnitTest {

    @Test
    void dayAndOvernightWindowMatching() {
        assertThat(ShiftService.matchesWindow(LocalTime.of(6, 0), LocalTime.of(6, 0), LocalTime.of(14, 0), false)).isTrue();
        assertThat(ShiftService.matchesWindow(LocalTime.of(13, 59), LocalTime.of(6, 0), LocalTime.of(14, 0), false)).isTrue();
        assertThat(ShiftService.matchesWindow(LocalTime.of(14, 0), LocalTime.of(6, 0), LocalTime.of(14, 0), false)).isFalse();

        // Night shift 22:00 -> 06:00: evening tail on same day, morning tail on next day
        assertThat(ShiftService.matchesWindow(LocalTime.of(22, 30), LocalTime.of(22, 0), LocalTime.of(6, 0), true)).isTrue();
        assertThat(ShiftService.matchesWindow(LocalTime.of(21, 59), LocalTime.of(22, 0), LocalTime.of(6, 0), true)).isFalse();
        assertThat(ShiftService.matchesOvernightTail(LocalTime.of(5, 59), LocalTime.of(6, 0))).isTrue();
        assertThat(ShiftService.matchesOvernightTail(LocalTime.of(6, 0), LocalTime.of(6, 0))).isFalse();
    }

    @Test
    void shiftHourValidationRejectsZeroAndInvertedWindows() {
        assertThatThrownBy(() -> ShiftService.validateShiftHours(LocalTime.of(8, 0), LocalTime.of(8, 0), false))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("identical");
        assertThatThrownBy(() -> ShiftService.validateShiftHours(LocalTime.of(14, 0), LocalTime.of(6, 0), false))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> ShiftService.validateShiftHours(LocalTime.of(6, 0), LocalTime.of(14, 0), true))
                .isInstanceOf(BusinessRuleException.class);
    }
}
