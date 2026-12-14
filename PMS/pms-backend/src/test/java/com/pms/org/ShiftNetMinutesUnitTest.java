package com.pms.org;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalTime;
import org.junit.jupiter.api.Test;

class ShiftNetMinutesUnitTest {

    @Test
    void calculatesStandardAndOvernightShiftsAndClampsExcessBreaks() {
        // 08:00 - 16:00 (480m) minus 30m break = 450m
        assertThat(ShiftService.shiftNetMinutes(LocalTime.of(8, 0), LocalTime.of(16, 0), 30, false))
                .isEqualTo(450);
        // Overnight 22:00 - 06:00 (480m) minus 45m break = 435m
        assertThat(ShiftService.shiftNetMinutes(LocalTime.of(22, 0), LocalTime.of(6, 0), 45, true))
                .isEqualTo(435);
        // Break exceeding shift duration clamps to 0
        assertThat(ShiftService.shiftNetMinutes(LocalTime.of(8, 0), LocalTime.of(9, 0), 90, false))
                .isZero();
        // Zero-length window returns 0
        assertThat(ShiftService.shiftNetMinutes(LocalTime.of(8, 0), LocalTime.of(8, 0), 0, false))
                .isZero();
    }
}
