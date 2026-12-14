package com.pms.wo;

import com.pms.platform.web.BusinessRuleException;
import com.pms.platform.web.ConflictException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Set;

/** Pure validation and calculation rules for production plans and scheduling. */
final class ProductionPlanValidation {

    private static final int MAX_PLAN_PERIOD_DAYS = 366;
    private static final int MAX_SCHEDULE_HORIZON_DAYS = 90;

    enum PlanStatus { DRAFT, CONFIRMED, CLOSED, CANCELLED }

    enum PlanLineSource { MANUAL, DEMAND }

    private ProductionPlanValidation() { }

    static String parseStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new BusinessRuleException("Status must not be blank");
        }
        String normalized = raw.trim().toUpperCase();
        try {
            PlanStatus.valueOf(normalized);
            return normalized;
        } catch (IllegalArgumentException e) {
            throw new BusinessRuleException("Invalid production plan status: " + raw);
        }
    }

    static String parseSource(String raw) {
        if (raw == null || raw.isBlank()) {
            return PlanLineSource.MANUAL.name();
        }
        String normalized = raw.trim().toUpperCase();
        try {
            PlanLineSource.valueOf(normalized);
            return normalized;
        } catch (IllegalArgumentException e) {
            throw new BusinessRuleException("Invalid plan line source: " + raw);
        }
    }

    static void validatePeriod(LocalDate from, LocalDate to) {
        if (from == null || to == null) {
            throw new BusinessRuleException("Planning period start and end dates are required");
        }
        if (to.isBefore(from)) {
            throw new BusinessRuleException("Planning period end cannot be before start");
        }
        if (ChronoUnit.DAYS.between(from, to) > MAX_PLAN_PERIOD_DAYS) {
            throw new BusinessRuleException("Planning period cannot exceed " + MAX_PLAN_PERIOD_DAYS + " days");
        }
    }

    static void validateScheduleHorizon(LocalDate from, LocalDate to) {
        if (from == null || to == null) {
            throw new BusinessRuleException("Schedule horizon start and end dates are required");
        }
        if (to.isBefore(from)) {
            throw new BusinessRuleException("Schedule end date cannot be before start date");
        }
        if (ChronoUnit.DAYS.between(from, to) > MAX_SCHEDULE_HORIZON_DAYS) {
            throw new BusinessRuleException("Schedule horizon cannot exceed " + MAX_SCHEDULE_HORIZON_DAYS + " days");
        }
    }

    static void validateLineDueDate(LocalDate dueDate, LocalDate periodFrom, LocalDate periodTo) {
        if (dueDate == null) {
            throw new BusinessRuleException("Plan line due date is required");
        }
        if (dueDate.isBefore(periodFrom) || dueDate.isAfter(periodTo)) {
            throw new BusinessRuleException("Plan line due date " + dueDate + " must be within the planning period (" + periodFrom + " to " + periodTo + ")");
        }
    }

    static void requireStatus(String current, Set<String> allowed, String message) {
        if (!allowed.contains(current)) {
            throw new ConflictException(message + " (current status: " + current + ")");
        }
    }

    static BigDecimal computeUtilizationPct(BigDecimal scheduledMinutes, int availableMinutes) {
        if (availableMinutes <= 0) {
            return null;
        }
        BigDecimal safeScheduled = scheduledMinutes == null ? BigDecimal.ZERO : scheduledMinutes;
        return safeScheduled.multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(availableMinutes), 1, RoundingMode.HALF_UP);
    }

    static BigDecimal remainingQty(BigDecimal plannedBaseQty, BigDecimal convertedBaseQty) {
        BigDecimal planned = plannedBaseQty == null ? BigDecimal.ZERO : plannedBaseQty;
        BigDecimal converted = convertedBaseQty == null ? BigDecimal.ZERO : convertedBaseQty;
        return planned.subtract(converted).max(BigDecimal.ZERO);
    }
}
