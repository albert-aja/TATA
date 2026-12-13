package com.pms.qc;

import com.pms.platform.web.BusinessRuleException;
import com.pms.platform.web.ConflictException;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Pure validation rules for NCR, Rework, and Recall lifecycles (unit-tested without database). */
final class QcPhase4bValidation {

    static final Set<String> NCR_DISPOSITIONS = Set.of("REWORK", "SCRAP", "USE_AS_IS", "RETURN_TO_SUPPLIER");
    static final Set<String> RECALL_SUBJECT_TYPES = Set.of("LOT", "SERIAL", "PALLET");
    static final Set<String> RECALL_FINDING_STATUSES = Set.of("FOUND", "QUARANTINED", "RETURNED", "REPLACED", "DISPOSED");

    private QcPhase4bValidation() { }

    static String normalizeDisposition(String raw) {
        String s = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
        if (!NCR_DISPOSITIONS.contains(s)) {
            throw new BusinessRuleException("Disposition must be REWORK, SCRAP, USE_AS_IS, or RETURN_TO_SUPPLIER");
        }
        return s;
    }

    static String normalizeRecallSubjectType(String raw) {
        String s = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
        if (!RECALL_SUBJECT_TYPES.contains(s)) {
            throw new BusinessRuleException("Recall subjectType must be LOT, SERIAL, or PALLET");
        }
        return s;
    }

    static String normalizeFindingStatus(String raw) {
        String s = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
        if (!RECALL_FINDING_STATUSES.contains(s)) {
            throw new BusinessRuleException("Finding status must be FOUND, QUARANTINED, RETURNED, REPLACED, or DISPOSED");
        }
        return s;
    }

    static String normalizeSeverity(String raw) {
        String s = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
        if (!QcValidation.SEVERITIES.contains(s)) {
            throw new BusinessRuleException("Severity must be MINOR, MAJOR, or CRITICAL");
        }
        return s;
    }

    /** Enforces four-eyes separation of duty (doc 09): approver/rejector cannot be the submitter. */
    static void requireDifferentActor(UUID submitter, UUID actor, String action) {
        if (Objects.equals(submitter, actor)) {
            throw new BusinessRuleException("FOUR_EYES_VIOLATION",
                    "You cannot " + action + " your own submission");
        }
    }

    static void requireReworkTransition(String current, String target) {
        boolean ok = switch (target) {
            case "IN_PROGRESS" -> "OPEN".equals(current);
            case "COMPLETED" -> "IN_PROGRESS".equals(current);
            case "CANCELLED" -> "OPEN".equals(current) || "IN_PROGRESS".equals(current);
            default -> false;
        };
        if (!ok) {
            throw new ConflictException("Cannot transition rework from " + current + " to " + target);
        }
    }
}
