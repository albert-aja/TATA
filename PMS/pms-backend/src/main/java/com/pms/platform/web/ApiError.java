package com.pms.platform.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.List;
import java.util.Map;

public record ApiError(
        Instant timestamp,
        int status,
        String error,
        String code,
        String message,
        String path,
        @JsonInclude(JsonInclude.Include.NON_NULL) String correlationId,
        @JsonInclude(JsonInclude.Include.NON_EMPTY) List<FieldError> fieldErrors,
        boolean retryable,
        @JsonInclude(JsonInclude.Include.NON_NULL) Map<String, Object> details) {

    public record FieldError(String field, String code, String message) {}

    public ApiError(Instant timestamp, int status, String error, String message, String path) {
        this(timestamp, status, error, defaultCode(status), message, path, null, List.of(), status >= 500, null);
    }

    public ApiError(Instant timestamp, int status, String error, String code, String message,
                    String path, boolean retryable, Map<String, Object> details) {
        this(timestamp, status, error, code, message, path, null, List.of(), retryable, details);
    }

    private static String defaultCode(int status) {
        return switch (status) {
            case 400 -> "BAD_REQUEST";
            case 401 -> "UNAUTHORIZED";
            case 403 -> "FORBIDDEN";
            case 404 -> "NOT_FOUND";
            case 405 -> "METHOD_NOT_ALLOWED";
            case 409 -> "CONFLICT";
            case 415 -> "UNSUPPORTED_MEDIA_TYPE";
            case 422 -> "BUSINESS_RULE_VIOLATION";
            case 426 -> "UPGRADE_REQUIRED";
            case 429 -> "RATE_LIMITED";
            default -> status >= 500 ? "INTERNAL_ERROR" : "ERROR";
        };
    }
}
