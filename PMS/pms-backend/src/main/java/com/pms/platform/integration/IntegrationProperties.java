package com.pms.platform.integration;

import java.util.Map;
import java.util.Optional;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("pms.integration")
public record IntegrationProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("5000") long pollMs,
        @DefaultValue("300") long maxSkewSeconds,
        @DefaultValue("3000") int connectTimeoutMs,
        @DefaultValue("10000") int readTimeoutMs,
        Map<String, String> partnerSecrets) {

    public IntegrationProperties {
        partnerSecrets = partnerSecrets == null ? Map.of() : Map.copyOf(partnerSecrets);
    }

    public Optional<String> resolveSecret(String secretRef) {
        if (secretRef == null || secretRef.isBlank()) {
            return Optional.empty();
        }
        String key = secretRef.trim();
        String configured = partnerSecrets.get(key);
        if (configured != null && !configured.isBlank()) {
            return Optional.of(configured);
        }
        String envName = "PMS_INTEG_SECRET_" + key.toUpperCase().replaceAll("[^A-Z0-9]+", "_");
        String fromEnv = System.getenv(envName);
        if (fromEnv != null && !fromEnv.isBlank()) {
            return Optional.of(fromEnv);
        }
        return Optional.empty();
    }
}
