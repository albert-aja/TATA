package com.pms.platform.web;

import java.util.Map;

public class BusinessRuleException extends RuntimeException {
    private final String code;
    private final Map<String, Object> details;

    public BusinessRuleException(String message) {
        this("BUSINESS_RULE_VIOLATION", message, null);
    }

    public BusinessRuleException(String code, String message) {
        this(code, message, null);
    }

    public BusinessRuleException(String code, String message, Map<String, Object> details) {
        super(message);
        this.code = code == null ? "BUSINESS_RULE_VIOLATION" : code;
        this.details = details == null || details.isEmpty() ? null : Map.copyOf(details);
    }

    public String code() {
        return code;
    }

    public Map<String, Object> details() {
        return details;
    }
}
