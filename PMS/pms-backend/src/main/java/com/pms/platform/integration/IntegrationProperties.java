package com.pms.platform.integration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("pms.integration")
public record IntegrationProperties(@DefaultValue("false") boolean enabled, @DefaultValue("5000") long pollMs) {
}
