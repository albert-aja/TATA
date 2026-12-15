package com.pms.approval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.pms.platform.web.BusinessRuleException;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ApprovalConditionEvaluatorTest {

    @Test
    void nullOrEmptyConditionAlwaysMatches() {
        assertThat(ApprovalConditionEvaluator.matches(null, Map.of())).isTrue();
        assertThat(ApprovalConditionEvaluator.matches(Map.of(), Map.of("qty_abs", 5))).isTrue();
    }

    @Test
    void evaluatesNumericComparisonsAcrossAllOperators() {
        Map<String, Object> metrics = Map.of("qty_abs", new BigDecimal("120.5"), "amount", 5000);
        assertThat(ApprovalConditionEvaluator.matches(Map.of("field", "qty_abs", "op", "gt", "value", 100), metrics)).isTrue();
        assertThat(ApprovalConditionEvaluator.matches(Map.of("field", "qty_abs", "op", "gt", "value", 150), metrics)).isFalse();
        assertThat(ApprovalConditionEvaluator.matches(Map.of("field", "qty_abs", "op", "gte", "value", 120.5), metrics)).isTrue();
        assertThat(ApprovalConditionEvaluator.matches(Map.of("field", "amount", "op", "lt", "value", 10000), metrics)).isTrue();
        assertThat(ApprovalConditionEvaluator.matches(Map.of("field", "amount", "op", "lte", "value", 5000), metrics)).isTrue();
        assertThat(ApprovalConditionEvaluator.matches(Map.of("field", "amount", "op", "eq", "value", 5000), metrics)).isTrue();
        assertThat(ApprovalConditionEvaluator.matches(Map.of("field", "amount", "op", "ne", "value", 1000), metrics)).isTrue();
    }

    @Test
    void evaluatesStringEqualityAndMissingMetric() {
        Map<String, Object> metrics = Map.of("item_kind", "FINISHED_GOOD");
        assertThat(ApprovalConditionEvaluator.matches(Map.of("field", "item_kind", "op", "eq", "value", "finished_good"), metrics)).isTrue();
        assertThat(ApprovalConditionEvaluator.matches(Map.of("field", "item_kind", "op", "ne", "value", "RAW_MATERIAL"), metrics)).isTrue();
        assertThat(ApprovalConditionEvaluator.matches(Map.of("field", "transfer_type", "op", "eq", "value", "INTER_WH"), metrics)).isFalse();
    }

    @Test
    void evaluatesAllAndAnyCompoundConditions() {
        Map<String, Object> cond = Map.of("all", List.of(
                Map.of("field", "qty_abs", "op", "gt", "value", 100),
                Map.of("any", List.of(
                        Map.of("field", "item_kind", "op", "eq", "value", "FINISHED_GOOD"),
                        Map.of("field", "amount", "op", "gte", "value", 1000)))));
        assertThat(ApprovalConditionEvaluator.matches(cond, Map.of("qty_abs", 150, "amount", 1000))).isTrue();
        assertThat(ApprovalConditionEvaluator.matches(cond, Map.of("qty_abs", 50, "amount", 1000))).isFalse();
    }

    @Test
    void validateRejectsInvalidOperatorAndNumericNonNumber() {
        assertThatThrownBy(() -> ApprovalConditionEvaluator.validate(Map.of("field", "qty_abs", "op", "regex", "value", ".*")))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> ApprovalConditionEvaluator.validate(Map.of("field", "qty_abs", "op", "gt", "value", "abc")))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> ApprovalConditionEvaluator.validate(Map.of("op", "eq", "value", "A")))
                .isInstanceOf(BusinessRuleException.class);
    }
}
