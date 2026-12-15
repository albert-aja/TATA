package com.pms.platform.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.pms.platform.integration.CostIntegrationPort.CostDigestEntry;
import com.pms.platform.integration.CostIntegrationPort.CostSnapshotView;
import com.pms.platform.integration.ShipmentIntegrationPort.PartnerReceiptCommand;
import com.pms.platform.integration.ShipmentIntegrationPort.PartnerReceiptLine;
import com.pms.platform.integration.ShipmentIntegrationPort.ReceiptSyncOutcome;
import com.pms.platform.integration.ShipmentIntegrationPort.ShipmentSyncView;
import com.pms.platform.web.BusinessRuleException;
import com.pms.platform.web.NotFoundException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Handles HMAC-authenticated partner inbound events and sync queries under /integration/v1/**.
 * Returns 404 when pms.integration.enabled=false so PMS operates strictly standalone by default.
 */
@Service
class IntegrationInboundService {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Set<String> RECEIPT_EVENTS = Set.of("sms.goods.received", "sms.goods.rejected");

    record AuthenticatedPartner(UUID id, String code) { }

    private final JdbcTemplate jdbc;
    private final IntegrationProperties props;
    private final InboxService inbox;
    private final ShipmentIntegrationPort shipments;
    private final CostIntegrationPort costs;
    private final Clock clock;

    IntegrationInboundService(JdbcTemplate jdbc,
                              IntegrationProperties props,
                              InboxService inbox,
                              ShipmentIntegrationPort shipments,
                              CostIntegrationPort costs,
                              Clock clock) {
        this.jdbc = jdbc;
        this.props = props;
        this.inbox = inbox;
        this.shipments = shipments;
        this.costs = costs;
        this.clock = clock;
    }

    AuthenticatedPartner authenticate(String partnerCode, String timestampHeader, String signatureHeader, byte[] rawBody) {
        if (!props.enabled()) {
            throw new NotFoundException("Integration is disabled");
        }
        if (partnerCode == null || partnerCode.isBlank()) {
            throw new BadCredentialsException("Missing X-Partner-Code header");
        }
        String normalizedCode = partnerCode.trim().toUpperCase();
        List<Map<String, Object>> rows = jdbc.queryForList("""
                select id, code, enabled, secret_ref
                  from integ.integration_partner
                 where upper(code) = ?""", normalizedCode);
        if (rows.isEmpty() || !Boolean.TRUE.equals(rows.get(0).get("enabled"))) {
            throw new BadCredentialsException("Unknown or disabled integration partner");
        }
        String secretRef = (String) rows.get(0).get("secret_ref");
        String secret = props.resolveSecret(secretRef)
                .orElseThrow(() -> new BadCredentialsException("Signing secret not configured for partner"));

        byte[] bodyBytes = rawBody == null ? new byte[0] : rawBody;
        if (!HmacIntegrationAuth.verify(
                secret,
                timestampHeader,
                signatureHeader,
                bodyBytes,
                clock.instant(),
                Duration.ofSeconds(props.maxSkewSeconds()))) {
            throw new BadCredentialsException("Invalid or expired integration HMAC signature");
        }
        return new AuthenticatedPartner((UUID) rows.get(0).get("id"), (String) rows.get(0).get("code"));
    }

    HandshakeResponse handshake(AuthenticatedPartner partner) {
        return new HandshakeResponse(
                partner.code(),
                "pms",
                List.of("v1"),
                List.of("sms.goods.received", "sms.goods.rejected"),
                clock.instant());
    }

    @Transactional
    InboundEventAck receiveEvent(AuthenticatedPartner partner, byte[] rawBody) {
        JsonNode root;
        try {
            root = JSON.readTree(rawBody == null ? new byte[0] : rawBody);
        } catch (Exception e) {
            throw new BusinessRuleException("Invalid integration event JSON");
        }

        UUID eventId = parseRequiredUuid(root, "eventId");
        String eventType = textOrNull(root, "eventType");
        if (eventType == null) {
            throw new BusinessRuleException("eventType is required");
        }
        int eventVersion = root.path("eventVersion").asInt(0);
        if (eventVersion != 1) {
            throw new BusinessRuleException("Unsupported eventVersion: " + eventVersion);
        }
        JsonNode payload = root.get("payload");
        if (payload == null || !payload.isObject()) {
            throw new BusinessRuleException("payload object is required");
        }

        AtomicReference<String> reconStatusRef = new AtomicReference<>();
        boolean processed = inbox.processOnce(eventId, partner.id(), eventType, () -> {
            if (RECEIPT_EVENTS.contains(eventType)) {
                reconStatusRef.set(processReceiptEvent(partner, eventId, eventType, payload));
            }
        });

        if (!processed) {
            UUID shipmentId = parseOptionalUuid(payload, "shipment_id");
            String existingRecon = shipmentId == null ? null : lookupReconciliationStatus(shipmentId);
            return new InboundEventAck(eventId, true, eventType, "DUPLICATE", existingRecon);
        }
        return new InboundEventAck(eventId, false, eventType, "PROCESSED", reconStatusRef.get());
    }

    @Transactional(readOnly = true)
    ShipmentSyncView getShipment(UUID shipmentId) {
        return shipments.findShipment(shipmentId)
                .orElseThrow(() -> new NotFoundException("Shipment not found: " + shipmentId));
    }

    @Transactional(readOnly = true)
    List<CostDigestEntry> costDigest(String factoryRef, Instant from) {
        return costs.digest(factoryRef, from);
    }

    @Transactional(readOnly = true)
    CostSnapshotView getCost(UUID costRef, Integer version) {
        return costs.findVersion(costRef, version)
                .orElseThrow(() -> new NotFoundException("Cost snapshot not found"));
    }

    private String processReceiptEvent(AuthenticatedPartner partner, UUID eventId, String eventType, JsonNode payload) {
        UUID shipmentId = parseRequiredUuid(payload, "shipment_id");
        UUID extReceiptId = parseOptionalUuid(payload, "external_receipt_id");
        String extReceiptNo = textOrNull(payload, "external_receipt_no");
        String receiverLeRef = textOrNull(payload, "receiver_legal_entity_ref");
        String transferType = textOrNull(payload, "transfer_type");
        boolean icAck = payload.path("intercompany_acknowledged").asBoolean(false);
        boolean rejectedEvent = "sms.goods.rejected".equals(eventType);

        List<PartnerReceiptLine> lines = new ArrayList<>();
        JsonNode linesNode = payload.get("lines");
        if (linesNode != null && linesNode.isArray()) {
            for (JsonNode ln : linesNode) {
                UUID lineId = parseRequiredUuid(ln, "line_id");
                BigDecimal qtyReceived = rejectedEvent
                        ? BigDecimal.ZERO
                        : decimalOrZero(ln.get("qty_received"));
                BigDecimal qtyRejected = decimalOrZero(ln.get("qty_rejected"));
                BigDecimal qtyUnmapped = decimalOrZero(ln.get("qty_unmapped"));
                String reason = textOrNull(ln, "variance_reason");
                if (rejectedEvent && reason == null) {
                    reason = "REJECTED";
                }
                List<String> serials = new ArrayList<>();
                JsonNode serNode = ln.get("serials_received");
                if (serNode != null && serNode.isArray()) {
                    for (JsonNode s : serNode) {
                        if (s.isTextual()) {
                            serials.add(s.asText());
                        }
                    }
                }
                lines.add(new PartnerReceiptLine(lineId, qtyReceived, qtyRejected, qtyUnmapped, reason, serials));
            }
        }

        ReceiptSyncOutcome outcome = shipments.applyPartnerReceipt(
                shipmentId,
                eventId,
                new PartnerReceiptCommand(partner.id(), partner.code(), receiverLeRef, transferType, icAck, lines));

        String reconStatus;
        if (outcome.entityMismatch()) {
            reconStatus = "ENTITY_MISMATCH";
        } else if (!outcome.variances().isEmpty() || rejectedEvent) {
            reconStatus = "VARIANCE_OPEN";
        } else {
            reconStatus = "MATCHED";
        }

        String variancesJson;
        try {
            variancesJson = JSON.writeValueAsString(outcome.variances());
        } catch (Exception e) {
            variancesJson = "[]";
        }

        jdbc.update("""
                insert into integ.shipment_reconciliation(
                    shipment_id, shipment_no, partner_id, partner_code, external_receipt_id, external_receipt_no,
                    status, variance_summary, last_event_id, updated_at)
                values (?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?, now())
                on conflict (shipment_id) do update
                   set shipment_no = excluded.shipment_no,
                       partner_id = excluded.partner_id,
                       partner_code = excluded.partner_code,
                       external_receipt_id = coalesce(excluded.external_receipt_id, integ.shipment_reconciliation.external_receipt_id),
                       external_receipt_no = coalesce(excluded.external_receipt_no, integ.shipment_reconciliation.external_receipt_no),
                       status = excluded.status,
                       variance_summary = excluded.variance_summary,
                       last_event_id = excluded.last_event_id,
                       updated_at = now()""",
                outcome.shipmentId(), outcome.shipmentNo(), partner.id(), partner.code(),
                extReceiptId, extReceiptNo, reconStatus, variancesJson, eventId);

        return reconStatus;
    }

    private String lookupReconciliationStatus(UUID shipmentId) {
        List<String> rows = jdbc.queryForList(
                "select status from integ.shipment_reconciliation where shipment_id = ?",
                String.class, shipmentId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private static UUID parseRequiredUuid(JsonNode node, String field) {
        String raw = textOrNull(node, field);
        if (raw == null) {
            throw new BusinessRuleException(field + " is required");
        }
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException e) {
            throw new BusinessRuleException(field + " must be a valid UUID");
        }
    }

    private static UUID parseOptionalUuid(JsonNode node, String field) {
        String raw = textOrNull(node, field);
        if (raw == null) {
            return null;
        }
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException e) {
            throw new BusinessRuleException(field + " must be a valid UUID");
        }
    }

    private static String textOrNull(JsonNode node, String field) {
        JsonNode child = node.get(field);
        if (child == null || child.isNull()) {
            return null;
        }
        String text = child.asText();
        return text == null || text.isBlank() ? null : text.trim();
    }

    private static BigDecimal decimalOrZero(JsonNode node) {
        if (node == null || node.isNull()) {
            return BigDecimal.ZERO;
        }
        if (node.isNumber()) {
            return node.decimalValue();
        }
        try {
            return new BigDecimal(node.asText().trim());
        } catch (Exception e) {
            throw new BusinessRuleException("Invalid decimal quantity: " + node.asText());
        }
    }
}
