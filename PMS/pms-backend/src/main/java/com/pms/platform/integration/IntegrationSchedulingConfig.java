package com.pms.platform.integration;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Scheduling is switched on only together with the dispatcher. */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "pms.integration.enabled", havingValue = "true")
class IntegrationSchedulingConfig {
}
