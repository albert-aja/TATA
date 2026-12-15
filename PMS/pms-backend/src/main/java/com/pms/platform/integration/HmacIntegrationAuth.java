package com.pms.platform.integration;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Shared HMAC-SHA256 request signer and verifier for partner /integration/v1/** calls. */
public final class HmacIntegrationAuth {

    public static final String HEADER_PARTNER = "X-Partner-Code";
    public static final String HEADER_TIMESTAMP = "X-Integration-Timestamp";
    public static final String HEADER_SIGNATURE = "X-Integration-Signature";

    private static final String PREFIX = "v1=";

    private HmacIntegrationAuth() { }

    public static String sign(String secret, long epochSeconds, byte[] body) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalArgumentException("Signing secret is required");
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            mac.update((epochSeconds + ".").getBytes(StandardCharsets.UTF_8));
            if (body != null && body.length > 0) {
                mac.update(body);
            }
            return PREFIX + HexFormat.of().formatHex(mac.doFinal());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC computation failed", e);
        }
    }

    public static boolean verify(String secret,
                                 String timestampHeader,
                                 String signatureHeader,
                                 byte[] body,
                                 Instant now,
                                 Duration maxSkew) {
        if (secret == null || secret.isBlank() || timestampHeader == null || signatureHeader == null) {
            return false;
        }
        long epochSeconds;
        try {
            epochSeconds = Long.parseLong(timestampHeader.trim());
        } catch (NumberFormatException e) {
            return false;
        }
        long skew = Math.abs(now.getEpochSecond() - epochSeconds);
        if (skew > maxSkew.getSeconds()) {
            return false;
        }
        String sig = signatureHeader.trim();
        if (!sig.startsWith(PREFIX)) {
            return false;
        }
        String expected = sign(secret, epochSeconds, body);
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                sig.getBytes(StandardCharsets.UTF_8));
    }
}
