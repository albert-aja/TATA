package com.pms.platform.jobs;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Enables periodic background jobs in production while keeping test contexts deterministic by default. */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "pms.jobs.enabled", havingValue = "true", matchIfMissing = false)
public class JobSchedulingConfig {
}
