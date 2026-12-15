package com.pms.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.pms.platform.web.BusinessRuleException;
import java.math.BigDecimal;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class StockCountValidationUnitTest {

    @Test
    void computesVarianceEnforcesFourEyesAndCompleteness() {
        assertThat(StockCountValidation.computeVariance(new BigDecimal("10"), new BigDecimal("7")))
                .isEqualByComparingTo("-3");
        assertThat(StockCountValidation.computeVariance(new BigDecimal("10"), new BigDecimal("12")))
                .isEqualByComparingTo("2");

        assertThatThrownBy(() -> StockCountValidation.requireNonNegativeCounted(new BigDecimal("-1")))
                .isInstanceOf(BusinessRuleException.class);

        UUID u1 = UUID.randomUUID();
        UUID u2 = UUID.randomUUID();
        StockCountValidation.requireDifferentApprover(u1, u2);
        assertThatThrownBy(() -> StockCountValidation.requireDifferentApprover(u1, u1))
                .isInstanceOf(BusinessRuleException.class);

        StockCountValidation.requireAllLinesCounted(2, 0);
        assertThatThrownBy(() -> StockCountValidation.requireAllLinesCounted(0, 0))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> StockCountValidation.requireAllLinesCounted(2, 1))
                .isInstanceOf(BusinessRuleException.class);

        StockCountValidation.requireStatus("SUBMITTED", Set.of("SUBMITTED"), "approve");
        assertThatThrownBy(() -> StockCountValidation.requireStatus("OPEN", Set.of("SUBMITTED"), "approve"))
                .isInstanceOf(BusinessRuleException.class);
    }
}
