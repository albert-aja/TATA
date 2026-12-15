package com.sms.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class HmacIntegrationAuthTest {

    private static final String SECRET = "super-secret-sms-key-123";
    private static final Instant NOW = Instant.parse("2026-12-14T10:00:00Z");

    @Test
    void signsAndVerifiesValidPayloadWithinSkewWindow() {
        byte[] body = "{\"eventId\":\"123\"}".getBytes(StandardCharsets.UTF_8);
        long ts = NOW.minusSeconds(45).getEpochSecond();
        String sig = HmacIntegrationAuth.sign(SECRET, ts, body);

        assertTrue(sig.startsWith("v1="));
        assertTrue(HmacIntegrationAuth.verify(SECRET, Long.toString(ts), sig, body, NOW, Duration.ofSeconds(300)));
    }

    @Test
    void rejectsExpiredTamperedOrWrongSecretRequests() {
        byte[] body = "{\"shipment\":\"SHP-1\"}".getBytes(StandardCharsets.UTF_8);
        long freshTs = NOW.getEpochSecond();
        String sig = HmacIntegrationAuth.sign(SECRET, freshTs, body);

        assertFalse(HmacIntegrationAuth.verify("wrong-secret", Long.toString(freshTs), sig, body, NOW, Duration.ofSeconds(300)));
        assertFalse(HmacIntegrationAuth.verify(SECRET, Long.toString(freshTs), sig, "{\"tampered\":true}".getBytes(StandardCharsets.UTF_8), NOW, Duration.ofSeconds(300)));

        long staleTs = NOW.minusSeconds(301).getEpochSecond();
        String staleSig = HmacIntegrationAuth.sign(SECRET, staleTs, body);
        assertFalse(HmacIntegrationAuth.verify(SECRET, Long.toString(staleTs), staleSig, body, NOW, Duration.ofSeconds(300)));
    }

    @Test
    void resolvesSecretsFromMapAndRejectsMissing() {
        IntegrationProperties props = new IntegrationProperties();
        props.getPartnerSecrets().put("pms-main", "secret-val");

        assertEquals("secret-val", props.resolveSecret("pms-main").orElseThrow());
        assertTrue(props.resolveSecret("unknown-ref").isEmpty());
    }
}
