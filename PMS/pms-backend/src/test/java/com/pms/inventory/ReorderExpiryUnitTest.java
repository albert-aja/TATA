package com.pms.inventory;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class ReorderExpiryUnitTest {

    @Test
    void computesSuggestedReorderQuantityAndThresholdTrigger() {
        assertThat(ReorderJobService.shouldTrigger(BigDecimal.valueOf(10), BigDecimal.valueOf(10))).isTrue();
        assertThat(ReorderJobService.shouldTrigger(BigDecimal.valueOf(7), BigDecimal.valueOf(10))).isTrue();
        assertThat(ReorderJobService.shouldTrigger(BigDecimal.valueOf(10.0001), BigDecimal.valueOf(10))).isFalse();

        // Target = reorderPoint + safetyStock when safetyStock provided; otherwise 2 * reorderPoint
        assertThat(ReorderJobService.computeSuggestedQty(BigDecimal.valueOf(10), BigDecimal.valueOf(5), BigDecimal.valueOf(7)))
                .isEqualByComparingTo(BigDecimal.valueOf(8));
        assertThat(ReorderJobService.computeSuggestedQty(BigDecimal.valueOf(10), null, BigDecimal.valueOf(4)))
                .isEqualByComparingTo(BigDecimal.valueOf(16));
        assertThat(ReorderJobService.computeSuggestedQty(BigDecimal.valueOf(1), BigDecimal.ZERO, BigDecimal.valueOf(1)))
                .isEqualByComparingTo(BigDecimal.ONE);
    }
}
