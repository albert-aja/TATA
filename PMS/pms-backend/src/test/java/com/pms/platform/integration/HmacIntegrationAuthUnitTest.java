package com.pms.platform.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class HmacIntegrationAuthUnitTest {

    @Test
    void verifiesValidSignatureAndRejectsTamperingWrongSecretOrExpiredTimestamp() {
        String secret = "test-hmac-secret-123";
        Instant now = Instant.parse("2026-12-14T10:00:00Z");
        long ts = now.getEpochSecond();
        byte[] body = "{\"eventId\":\"abc\"}".getBytes(StandardCharsets.UTF_8);

        String sig = HmacIntegrationAuth.sign(secret, ts, body);
        assertThat(sig).startsWith("v1=");

        assertThat(HmacIntegrationAuth.verify(secret, Long.toString(ts), sig, body, now.plusSeconds(30), Duration.ofMinutes(5)))
                .isTrue();
        assertThat(HmacIntegrationAuth.verify(secret, Long.toString(ts), sig, "{\"eventId\":\"tampered\"}".getBytes(StandardCharsets.UTF_8), now, Duration.ofMinutes(5)))
                .isFalse();
        assertThat(HmacIntegrationAuth.verify("other-secret", Long.toString(ts), sig, body, now, Duration.ofMinutes(5)))
                .isFalse();
        assertThat(HmacIntegrationAuth.verify(secret, Long.toString(ts), sig, body, now.plusSeconds(301), Duration.ofMinutes(5)))
                .isFalse();
        assertThat(HmacIntegrationAuth.verify(secret, "not-a-number", sig, body, now, Duration.ofMinutes(5)))
                .isFalse();
    }
}
