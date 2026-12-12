package com.pms.platform.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.Map;

public record ApiError(
        Instant timestamp,
        int status,
        String error,
        String code,
        String message,
        String path,
        boolean retryable,
        @JsonInclude(JsonInclude.Include.NON_NULL) Map<String, Object> details) {

    public ApiError(Instant timestamp, int status, String error, String message, String path) {
        this(timestamp, status, error, defaultCode(status), message, path, status >= 500, null);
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
            default -> status >= 500 ? "INTERNAL_ERROR" : "ERROR";
        };
    }
}
