package com.sms.integration;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration properties for optional PMS ⇄ SMS integration.
 * Integration is disabled by default so SMS operates strictly standalone.
 */
@ConfigurationProperties(prefix = "sms.integration")
public class IntegrationProperties {

    private boolean enabled = false;
    private int connectTimeoutMs = 5000;
    private int readTimeoutMs = 10000;
    private long maxSkewSeconds = 300L;
    private long dispatchIntervalMs = 5000L;
    private Map<String, String> partnerSecrets = new LinkedHashMap<>();

    public boolean enabled() {
        return enabled;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public int connectTimeoutMs() {
        return connectTimeoutMs;
    }

    public int getConnectTimeoutMs() {
        return connectTimeoutMs;
    }

    public void setConnectTimeoutMs(int connectTimeoutMs) {
        this.connectTimeoutMs = connectTimeoutMs;
    }

    public int readTimeoutMs() {
        return readTimeoutMs;
    }

    public int getReadTimeoutMs() {
        return readTimeoutMs;
    }

    public void setReadTimeoutMs(int readTimeoutMs) {
        this.readTimeoutMs = readTimeoutMs;
    }

    public long maxSkewSeconds() {
        return maxSkewSeconds;
    }

    public long getMaxSkewSeconds() {
        return maxSkewSeconds;
    }

    public void setMaxSkewSeconds(long maxSkewSeconds) {
        this.maxSkewSeconds = maxSkewSeconds;
    }

    public long dispatchIntervalMs() {
        return dispatchIntervalMs;
    }

    public long getDispatchIntervalMs() {
        return dispatchIntervalMs;
    }

    public void setDispatchIntervalMs(long dispatchIntervalMs) {
        this.dispatchIntervalMs = dispatchIntervalMs;
    }

    public Map<String, String> getPartnerSecrets() {
        return partnerSecrets;
    }

    public void setPartnerSecrets(Map<String, String> partnerSecrets) {
        this.partnerSecrets = partnerSecrets != null ? new LinkedHashMap<>(partnerSecrets) : new LinkedHashMap<>();
    }

    public Optional<String> resolveSecret(String secretRef) {
        if (secretRef == null || secretRef.isBlank()) {
            return Optional.empty();
        }
        String trimmed = secretRef.trim();
        String configured = partnerSecrets.get(trimmed);
        if (configured != null && !configured.isBlank()) {
            return Optional.of(configured.trim());
        }
        String envKey = "SMS_INTEG_SECRET_" + trimmed.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "_");
        String fromEnv = System.getenv(envKey);
        if (fromEnv != null && !fromEnv.isBlank()) {
            return Optional.of(fromEnv.trim());
        }
        return Optional.empty();
    }
}
