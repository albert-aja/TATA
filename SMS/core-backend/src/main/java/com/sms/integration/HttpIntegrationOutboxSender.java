package com.sms.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Signed HTTP transport for SMS integration outbox events.
 * Active only when sms.integration.enabled=true and no custom sender bean is supplied.
 */
@Component
@ConditionalOnProperty(name = "sms.integration.enabled", havingValue = "true")
@ConditionalOnMissingBean(IntegrationOutboxSender.class)
public class HttpIntegrationOutboxSender implements IntegrationOutboxSender {

    private final JdbcTemplate jdbc;
    private final IntegrationProperties props;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final RestClient client;

    public HttpIntegrationOutboxSender(JdbcTemplate jdbc,
                                       IntegrationProperties props,
                                       ObjectMapper objectMapper,
                                       Clock clock) {
        this.jdbc = jdbc;
        this.props = props;
        this.objectMapper = objectMapper;
        this.clock = clock;
        SimpleClientHttpRequestFactory rf = new SimpleClientHttpRequestFactory();
        rf.setConnectTimeout(props.connectTimeoutMs());
        rf.setReadTimeout(props.readTimeoutMs());
        this.client = RestClient.builder().requestFactory(rf).build();
    }

    @Override
    public SendResult send(OutboxMessage message) {
        long startNs = System.nanoTime();
        List<Map<String, Object>> rows = jdbc.queryForList("""
                select code, base_url, secret_ref, enabled
                  from integration_partner
                 where upper(code) = upper(?)""", message.partnerCode());
        if (rows.isEmpty()) {
            return new SendResult(false, null, "Partner not found: " + message.partnerCode(), elapsedMs(startNs));
        }
        Map<String, Object> partner = rows.get(0);
        if (!Boolean.TRUE.equals(partner.get("enabled"))) {
            return new SendResult(false, null, "Partner disabled: " + message.partnerCode(), elapsedMs(startNs));
        }
        String baseUrl = (String) partner.get("base_url");
        if (baseUrl == null || baseUrl.isBlank()) {
            return new SendResult(false, null, "Partner baseUrl is missing", elapsedMs(startNs));
        }
        String secretRef = (String) partner.get("secret_ref");
        String secret = props.resolveSecret(secretRef).orElse(null);
        if (secret == null) {
            return new SendResult(false, null, "Missing signing secret for secretRef " + secretRef, elapsedMs(startNs));
        }

        try {
            byte[] body = envelopeJson(message);
            long epoch = Instant.now(clock).getEpochSecond();
            String sig = HmacIntegrationAuth.sign(secret, epoch, body);
            String target = baseUrl.replaceAll("/+$", "") + "/integration/v1/events";

            ResponseEntity<String> resp = client.post()
                    .uri(target)
                    .contentType(MediaType.APPLICATION_JSON)
                    .header(HmacIntegrationAuth.HEADER_PARTNER, (String) partner.get("code"))
                    .header(HmacIntegrationAuth.HEADER_TIMESTAMP, Long.toString(epoch))
                    .header(HmacIntegrationAuth.HEADER_SIGNATURE, sig)
                    .body(body)
                    .retrieve()
                    .toEntity(String.class);

            int status = resp.getStatusCode().value();
            boolean ok = resp.getStatusCode().is2xxSuccessful();
            return new SendResult(ok, status, ok ? null : "HTTP " + status, elapsedMs(startNs));
        } catch (Exception e) {
            return new SendResult(false, null, e.getMessage(), elapsedMs(startNs));
        }
    }

    private byte[] envelopeJson(OutboxMessage m) throws Exception {
        JsonNode payloadNode = objectMapper.readTree(m.payloadJson());
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("eventId", m.eventId());
        envelope.put("eventType", m.eventType());
        envelope.put("eventVersion", m.eventVersion());
        envelope.put("occurredAt", Instant.now(clock).toString());
        envelope.put("producer", Map.of("system", "sms"));
        envelope.put("correlationId", m.correlationId() != null ? m.correlationId() : m.eventId());
        envelope.put("aggregate", Map.of(
                "type", m.aggregateType(),
                "id", m.aggregateId(),
                "version", m.aggregateVersion()));
        envelope.put("payload", payloadNode);
        return objectMapper.writeValueAsBytes(envelope);
    }

    private static long elapsedMs(long startNs) {
        return Math.max(0L, (System.nanoTime() - startNs) / 1_000_000L);
    }
}
