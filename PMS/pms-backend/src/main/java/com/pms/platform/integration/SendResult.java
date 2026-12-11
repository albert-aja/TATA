package com.pms.platform.integration;

public record SendResult(boolean success, Integer httpStatus, String error, long latencyMs) {
}
