package com.pms.platform.jobs;

/** Summary returned by one job invocation. */
public record JobRunResult(String status, int itemsProcessed) { }
