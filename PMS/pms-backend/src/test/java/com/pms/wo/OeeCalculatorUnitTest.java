package com.pms.wo;

import static org.assertj.core.api.Assertions.assertThat;

import com.pms.wo.OeeCalculator.OeeInput;
import com.pms.wo.OeeCalculator.OeeResult;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class OeeCalculatorUnitTest {

    @Test
    void computesAvailabilityPerformanceQualityAndOeeWhenAllDataPresent() {
        // 480 planned min (28,800s), 2,880s unplanned downtime (90.0% avail -> 25,920s run)
        // 432 total units (410 good + 22 defect -> 94.9% quality)
        // ideal cycle 54s/unit => 432 * 54 = 23,328s / 25,920s = 90.0% performance
        // OEE = 0.90 * 0.90 * (410/432) = 0.76875 -> 76.9%
        OeeResult res = OeeCalculator.compute(new OeeInput(
                480, 2880L, 1800L,
                new BigDecimal("410"), new BigDecimal("22"),
                new BigDecimal("54"), false, false));

        assertThat(res.dataStatus()).isEqualTo("COMPUTED");
        assertThat(res.insufficientReason()).isNull();
        assertThat(res.availabilityPct()).isEqualByComparingTo("90.0");
        assertThat(res.performancePct()).isEqualByComparingTo("90.0");
        assertThat(res.qualityPct()).isEqualByComparingTo("94.9");
        assertThat(res.oeePct()).isEqualByComparingTo("76.9");
    }

    @Test
    void refusesMisleadingNumbersWhenCoverageOrCycleDataMissing() {
        assertThat(OeeCalculator.compute(new OeeInput(0, 0, 0, BigDecimal.TEN, BigDecimal.ZERO, BigDecimal.TEN, false, false))
                .dataStatus()).isEqualTo("INSUFFICIENT_DATA");

        assertThat(OeeCalculator.compute(new OeeInput(480, 0, 0, BigDecimal.TEN, BigDecimal.ZERO, BigDecimal.TEN, false, true))
                .insufficientReason()).contains("Unclosed downtime");

        assertThat(OeeCalculator.compute(new OeeInput(60, 4000L, 0, BigDecimal.TEN, BigDecimal.ZERO, BigDecimal.TEN, false, false))
                .insufficientReason()).contains("Zero net run time");

        assertThat(OeeCalculator.compute(new OeeInput(480, 0, 0, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.TEN, false, false))
                .insufficientReason()).contains("No production output");

        assertThat(OeeCalculator.compute(new OeeInput(480, 0, 0, BigDecimal.TEN, BigDecimal.ZERO, null, true, false))
                .insufficientReason()).contains("Missing ideal cycle time");
    }
}
