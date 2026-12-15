package com.pms.approval;

import com.pms.platform.web.BusinessRuleException;
import java.math.BigDecimal;
import java.util.Collection;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Evaluates declarative JSON condition expressions (e.g. {@code {"field":"qty_abs","op":"gt","value":100}})
 * against document submission metrics to decide whether a policy step applies or is skipped.
 */
final class ApprovalConditionEvaluator {

    private static final Set<String> OPS = Set.of("eq", "ne", "gt", "gte", "lt", "lte");

    private ApprovalConditionEvaluator() {
    }

    static void validate(Map<String, Object> condition) {
        if (condition == null || condition.isEmpty()) {
            return;
        }
        if (condition.containsKey("all")) {
            Object raw = condition.get("all");
            if (!(raw instanceof Collection<?> list) || list.isEmpty()) {
                throw new BusinessRuleException("Condition 'all' must be a non-empty list");
            }
            for (Object item : list) {
                validateChild(item);
            }
            return;
        }
        if (condition.containsKey("any")) {
            Object raw = condition.get("any");
            if (!(raw instanceof Collection<?> list) || list.isEmpty()) {
                throw new BusinessRuleException("Condition 'any' must be a non-empty list");
            }
            for (Object item : list) {
                validateChild(item);
            }
            return;
        }
        Object fieldObj = condition.get("field");
        if (!(fieldObj instanceof String field) || field.isBlank()) {
            throw new BusinessRuleException("Condition requires a non-blank 'field'");
        }
        Object opObj = condition.get("op");
        if (!(opObj instanceof String op) || !OPS.contains(op.trim().toLowerCase(Locale.ROOT))) {
            throw new BusinessRuleException("Unsupported condition operator: " + opObj + " (allowed: eq, ne, gt, gte, lt, lte)");
        }
        if (!condition.containsKey("value") || condition.get("value") == null) {
            throw new BusinessRuleException("Condition requires a non-null 'value'");
        }
        String normOp = op.trim().toLowerCase(Locale.ROOT);
        if (!normOp.equals("eq") && !normOp.equals("ne") && toBigDecimal(condition.get("value")) == null) {
            throw new BusinessRuleException("Numeric comparison operator '" + normOp + "' requires a numeric value");
        }
    }

    @SuppressWarnings("unchecked")
    private static void validateChild(Object item) {
        if (!(item instanceof Map<?, ?> map)) {
            throw new BusinessRuleException("Compound condition entries must be objects");
        }
        validate((Map<String, Object>) map);
    }

    @SuppressWarnings("unchecked")
    static boolean matches(Map<String, Object> condition, Map<String, Object> metrics) {
        if (condition == null || condition.isEmpty()) {
            return true;
        }
        Map<String, Object> safeMetrics = metrics == null ? Map.of() : metrics;
        if (condition.containsKey("all")) {
            Object raw = condition.get("all");
            if (!(raw instanceof Collection<?> list) || list.isEmpty()) {
                return false;
            }
            for (Object item : list) {
                if (!(item instanceof Map<?, ?> m) || !matches((Map<String, Object>) m, safeMetrics)) {
                    return false;
                }
            }
            return true;
        }
        if (condition.containsKey("any")) {
            Object raw = condition.get("any");
            if (!(raw instanceof Collection<?> list) || list.isEmpty()) {
                return false;
            }
            for (Object item : list) {
                if (item instanceof Map<?, ?> m && matches((Map<String, Object>) m, safeMetrics)) {
                    return true;
                }
            }
            return false;
        }
        Object fieldObj = condition.get("field");
        Object opObj = condition.get("op");
        Object expected = condition.get("value");
        if (!(fieldObj instanceof String field) || !(opObj instanceof String op) || expected == null) {
            return false;
        }
        Object actual = safeMetrics.get(field);
        if (actual == null) {
            return false;
        }
        String normOp = op.trim().toLowerCase(Locale.ROOT);
        BigDecimal leftNum = toBigDecimal(actual);
        BigDecimal rightNum = toBigDecimal(expected);
        if (leftNum != null && rightNum != null) {
            int cmp = leftNum.compareTo(rightNum);
            return switch (normOp) {
                case "eq" -> cmp == 0;
                case "ne" -> cmp != 0;
                case "gt" -> cmp > 0;
                case "gte" -> cmp >= 0;
                case "lt" -> cmp < 0;
                case "lte" -> cmp <= 0;
                default -> false;
            };
        }
        String leftStr = Objects.toString(actual).trim();
        String rightStr = Objects.toString(expected).trim();
        return switch (normOp) {
            case "eq" -> leftStr.equalsIgnoreCase(rightStr);
            case "ne" -> !leftStr.equalsIgnoreCase(rightStr);
            default -> false;
        };
    }

    private static BigDecimal toBigDecimal(Object val) {
        if (val instanceof BigDecimal bd) {
            return bd;
        }
        if (val instanceof Number n) {
            return BigDecimal.valueOf(n.doubleValue());
        }
        if (val instanceof String s && !s.isBlank()) {
            try {
                return new BigDecimal(s.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }
}
