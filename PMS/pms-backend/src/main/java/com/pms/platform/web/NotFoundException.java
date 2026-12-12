package com.pms.platform.web;

public class NotFoundException extends RuntimeException {
    private final String code;

    public NotFoundException(String message) {
        this("NOT_FOUND", message);
    }

    public NotFoundException(String code, String message) {
        super(message);
        this.code = code == null ? "NOT_FOUND" : code;
    }

    public String code() {
        return code;
    }
}
