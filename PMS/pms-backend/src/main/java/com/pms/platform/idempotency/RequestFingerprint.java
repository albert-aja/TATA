package com.pms.platform.idempotency;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.DecimalNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/**
 * Computes deterministic SHA-256 fingerprints over canonical requests (doc 08 §1.2):
 * sorted JSON keys and normalised numbers (1.0 == 1.00 == 1) so equivalent payloads match.
 */
final class RequestFingerprint {

    private RequestFingerprint() {}

    static String sha256(ObjectMapper mapper, String operation, UUID principalId, Object payload) {
        try {
            ObjectMapper canonicalMapper = mapper.copy()
                    .configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);
            JsonNode tree = payload == null
                    ? canonicalMapper.nullNode()
                    : canonicalMapper.valueToTree(payload);
            JsonNode normalized = normalize(canonicalMapper, tree);
            String json = canonicalMapper.writeValueAsString(normalized);
            String input = operation + "|" + principalId + "|" + json;
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to compute request fingerprint", e);
        }
    }

    private static JsonNode normalize(ObjectMapper mapper, JsonNode node) {
        if (node == null || node.isNull()) {
            return mapper.nullNode();
        }
        if (node.isObject()) {
            ObjectNode out = mapper.createObjectNode();
            List<String> keys = new ArrayList<>();
            node.fieldNames().forEachRemaining(keys::add);
            Collections.sort(keys);
            for (String k : keys) {
                out.set(k, normalize(mapper, node.get(k)));
            }
            return out;
        }
        if (node.isArray()) {
            ArrayNode out = mapper.createArrayNode();
            for (JsonNode child : node) {
                out.add(normalize(mapper, child));
            }
            return out;
        }
        if (node.isNumber()) {
            BigDecimal bd = node.decimalValue().stripTrailingZeros();
            if (bd.scale() < 0) {
                bd = bd.setScale(0);
            }
            return new DecimalNode(bd);
        }
        return node;
    }
}
