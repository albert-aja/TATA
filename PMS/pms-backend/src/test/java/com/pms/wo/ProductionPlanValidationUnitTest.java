package com.pms.wo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.pms.platform.web.BusinessRuleException;
import com.pms.platform.web.ConflictException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ProductionPlanValidationUnitTest {

    @Test
    void validatesPlanningPeriodsAndScheduleHorizons() {
        LocalDate start = LocalDate.of(2026, 12, 1);
        ProductionPlanValidation.validatePeriod(start, start.plusDays(30));
        ProductionPlanValidation.validateScheduleHorizon(start, start.plusDays(14));

        assertThatThrownBy(() -> ProductionPlanValidation.validatePeriod(start, start.minusDays(1)))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> ProductionPlanValidation.validatePeriod(start, start.plusDays(400)))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> ProductionPlanValidation.validateScheduleHorizon(start, start.plusDays(91)))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> ProductionPlanValidation.validateLineDueDate(start.plusDays(35), start, start.plusDays(30)))
                .isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void computesUtilizationAndRemainingQtySafely() {
        assertThat(ProductionPlanValidation.computeUtilizationPct(new BigDecimal("240"), 0)).isNull();
        assertThat(ProductionPlanValidation.computeUtilizationPct(new BigDecimal("240"), 480))
                .isEqualByComparingTo("50.0");
        assertThat(ProductionPlanValidation.computeUtilizationPct(new BigDecimal("600"), 480))
                .isEqualByComparingTo("125.0");

        assertThat(ProductionPlanValidation.remainingQty(new BigDecimal("100"), new BigDecimal("40")))
                .isEqualByComparingTo("60");
        assertThat(ProductionPlanValidation.remainingQty(new BigDecimal("100"), new BigDecimal("120")))
                .isEqualByComparingTo("0");
    }

    @Test
    void parsesStatusSourceAndGuardsTransitions() {
        assertThat(ProductionPlanValidation.parseStatus(" confirmed ")).isEqualTo("CONFIRMED");
        assertThat(ProductionPlanValidation.parseSource(null)).isEqualTo("MANUAL");
        assertThat(ProductionPlanValidation.parseSource("demand")).isEqualTo("DEMAND");

        assertThatThrownBy(() -> ProductionPlanValidation.parseStatus("RELEASED"))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> ProductionPlanValidation.parseSource("FORECAST"))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> ProductionPlanValidation.requireStatus("DRAFT", Set.of("CONFIRMED"), "Plan must be confirmed"))
                .isInstanceOf(ConflictException.class);
    }
}
