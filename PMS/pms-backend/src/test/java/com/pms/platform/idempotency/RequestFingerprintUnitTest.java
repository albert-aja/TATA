package com.pms.platform.idempotency;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RequestFingerprintUnitTest {

    private final ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());

    @Test
    void equivalentPayloadsWithDifferentKeyOrderAndDecimalScaleMatch() {
        UUID principal = UUID.fromString("00000000-0000-0000-0000-000000000001");
        Map<String, Object> a = new LinkedHashMap<>();
        a.put("qty", new BigDecimal("1.00"));
        a.put("note", "ok");

        Map<String, Object> b = new LinkedHashMap<>();
        b.put("note", "ok");
        b.put("qty", new BigDecimal("1.0"));

        String fpA = RequestFingerprint.sha256(mapper, "adjustment.approve", principal, a);
        String fpB = RequestFingerprint.sha256(mapper, "adjustment.approve", principal, b);
        assertThat(fpA).hasSize(64).isEqualTo(fpB);
    }

    @Test
    void differentPayloadOrPrincipalProducesDifferentFingerprint() {
        UUID p1 = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID p2 = UUID.fromString("00000000-0000-0000-0000-000000000002");

        String fp1 = RequestFingerprint.sha256(mapper, "adjustment.approve", p1, Map.of("qty", 1));
        String fp2 = RequestFingerprint.sha256(mapper, "adjustment.approve", p1, Map.of("qty", 2));
        String fp3 = RequestFingerprint.sha256(mapper, "adjustment.approve", p2, Map.of("qty", 1));

        assertThat(fp1).isNotEqualTo(fp2);
        assertThat(fp1).isNotEqualTo(fp3);
    }
}
