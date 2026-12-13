package com.pms.qc;

import com.pms.platform.web.BusinessRuleException;
import java.math.BigDecimal;
import java.util.Locale;
import java.util.Set;

/** Pure validation and spec evaluation helpers for Quality Core (unit-tested without database). */
final class QcValidation {

    static final long MAX_ATTACHMENT_BYTES = 10L * 1024L * 1024L;
    static final Set<String> ALLOWED_CONTENT_TYPES = Set.of("image/jpeg", "image/png", "image/webp", "application/pdf");
    static final Set<String> PLAN_TYPES = Set.of("INCOMING", "IN_PROCESS", "FINAL");
    static final Set<String> CHECK_TYPES = Set.of("PASS_FAIL", "NUMERIC", "TEXT", "PHOTO");
    static final Set<String> RESULT_VALUES = Set.of("PASS", "FAIL", "NA");
    static final Set<String> SEVERITIES = Set.of("MINOR", "MAJOR", "CRITICAL");
    static final Set<String> COMPLETION_OUTCOMES = Set.of("PASSED", "FAILED", "CONDITIONAL");

    private QcValidation() { }

    /** Evaluates whether a numeric reading is inside [specMin, specMax] (inclusive). */
    static boolean isWithinSpec(BigDecimal value, BigDecimal specMin, BigDecimal specMax) {
        if (value == null) {
            return false;
        }
        if (specMin != null && value.compareTo(specMin) < 0) {
            return false;
        }
        if (specMax != null && value.compareTo(specMax) > 0) {
            return false;
        }
        return true;
    }

    /**
     * Resolves or validates the result for a checklist item.
     * Numeric items auto-compute PASS/FAIL when result is omitted, and reject PASS when out of spec.
     */
    static String resolveChecklistResult(String checkType, BigDecimal specMin, BigDecimal specMax,
                                         BigDecimal valueNumeric, String valueText, String requestedResult) {
        String normalized = requestedResult == null || requestedResult.isBlank()
                ? null : requestedResult.trim().toUpperCase(Locale.ROOT);
        if (normalized != null && !RESULT_VALUES.contains(normalized)) {
            throw new BusinessRuleException("Unknown checklist result: " + requestedResult);
        }
        if ("NA".equals(normalized)) {
            return "NA";
        }
        if ("NUMERIC".equals(checkType)) {
            if (valueNumeric == null) {
                if ("FAIL".equals(normalized)) {
                    return "FAIL";
                }
                throw new BusinessRuleException("A numeric value is required for NUMERIC checklist items");
            }
            boolean inSpec = isWithinSpec(valueNumeric, specMin, specMax);
            if ("PASS".equals(normalized) && !inSpec) {
                throw new BusinessRuleException("NUMERIC_OUT_OF_SPEC",
                        "Numeric value " + valueNumeric.stripTrailingZeros().toPlainString() + " is outside specification bounds");
            }
            return normalized != null ? normalized : (inSpec ? "PASS" : "FAIL");
        }
        if (normalized == null) {
            if ("TEXT".equals(checkType) && valueText != null && !valueText.isBlank()) {
                return "PASS";
            }
            throw new BusinessRuleException("Checklist result (PASS, FAIL, or NA) is required");
        }
        return normalized;
    }

    /** Enforces critical-defect/critical-item gating on completion outcome. */
    static String validateOutcome(String rawOutcome, boolean hasCriticalFailure) {
        String outcome = rawOutcome == null ? "" : rawOutcome.trim().toUpperCase(Locale.ROOT);
        if (!COMPLETION_OUTCOMES.contains(outcome)) {
            throw new BusinessRuleException("Outcome must be PASSED, FAILED, or CONDITIONAL");
        }
        if ("PASSED".equals(outcome) && hasCriticalFailure) {
            throw new BusinessRuleException("CRITICAL_QC_FAILURE",
                    "Cannot mark inspection PASSED when a critical checklist item or critical defect failed; use FAILED or CONDITIONAL with QC_OVERRIDE");
        }
        return outcome;
    }

    static String validateAttachmentTypeAndSize(String rawContentType, long sizeBytes) {
        if (sizeBytes <= 0 || sizeBytes > MAX_ATTACHMENT_BYTES) {
            throw new BusinessRuleException("Attachment size must be between 1 byte and 10 MB");
        }
        String ct = rawContentType == null ? "" : rawContentType.trim().toLowerCase(Locale.ROOT);
        int semi = ct.indexOf(';');
        if (semi >= 0) {
            ct = ct.substring(0, semi).trim();
        }
        if (!ALLOWED_CONTENT_TYPES.contains(ct)) {
            throw new BusinessRuleException("Unsupported attachment type: " + rawContentType
                    + " (allowed: image/jpeg, image/png, image/webp, application/pdf)");
        }
        return ct;
    }

    static String sanitizeFileName(String original) {
        if (original == null || original.isBlank()) {
            return "attachment";
        }
        String base = original.replace('\\', '/');
        int slash = base.lastIndexOf('/');
        if (slash >= 0) {
            base = base.substring(slash + 1);
        }
        String cleaned = base.replaceAll("[^a-zA-Z0-9._-]", "_");
        if (cleaned.isBlank() || ".".equals(cleaned) || "..".equals(cleaned)) {
            return "attachment";
        }
        return cleaned.length() > 120 ? cleaned.substring(cleaned.length() - 120) : cleaned;
    }
}
