package com.sms.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sms.common.web.BusinessRuleException;
import com.sms.common.web.NotFoundException;
import com.sms.costing.CostSnapshotIngestionService;
import com.sms.integration.IntegrationDtos.HandshakeResponse;
import com.sms.integration.IntegrationDtos.InboundEventAck;
import com.sms.integration.PmsLinkResolver.ResolvedProductLink;
import com.sms.inventory.StockUnitRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Handles HMAC-authenticated inbound events from PMS partners under /integration/v1/**.
 * Returns 404 when sms.integration.enabled=false so SMS runs standalone cleanly by default.
 */
@Service
@RequiredArgsConstructor
public class IntegrationPartnerInboundService {

    public record AuthenticatedPartner(UUID id, String code) { }

    private final JdbcTemplate jdbc;
    private final IntegrationProperties props;
    private final ObjectMapper objectMapper;
    private final PmsLinkResolver linkResolver;
    private final StockUnitRepository stockUnitRepository;
    private final Clock clock;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private CostSnapshotIngestionService costSnapshotIngestionService;

    public AuthenticatedPartner authenticate(String partnerCode,
                                             String timestampHeader,
                                             String signatureHeader,
                                             byte[] rawBody) {
        if (!props.enabled()) {
            throw new NotFoundException("Integration is disabled");
        }
        if (partnerCode == null || partnerCode.isBlank()) {
            throw new BadCredentialsException("Missing X-Partner-Code header");
        }
        List<Map<String, Object>> rows = jdbc.queryForList("""
                select id, code, enabled, secret_ref
                  from integration_partner
                 where upper(code) = upper(?)""", partnerCode.trim());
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

    public HandshakeResponse handshake(AuthenticatedPartner partner) {
        return new HandshakeResponse(
                partner.code(),
                "sms",
                List.of("v1"),
                List.of(
                        "pms.shipment.dispatched",
                        "pms.shipment.cancelled",
                        "pms.cost.standard_revision.published",
                        "pms.cost.production_finalized",
                        "pms.cost.correction_published"),
                clock.instant());
    }

    @Transactional
    public InboundEventAck receiveEvent(AuthenticatedPartner partner, byte[] rawBody) {
        JsonNode root;
        try {
            root = objectMapper.readTree(rawBody == null ? new byte[0] : rawBody);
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
        UUID correlationId = parseOptionalUuid(root, "correlationId");

        int inserted = jdbc.update("""
                insert into integration_inbox_event (event_id, partner_id, event_type, status, received_at)
                values (?, ?, ?, 'PROCESSING', now())
                on conflict (event_id) do nothing""",
                eventId, partner.id(), eventType);

        if (inserted == 0) {
            UUID extShipmentId = parseOptionalUuid(payload, "shipment_id");
            Map<String, Object> existing = extShipmentId == null ? null : findInboundByExternalId(extShipmentId);
            return new InboundEventAck(
                    eventId,
                    true,
                    eventType,
                    "DUPLICATE",
                    existing != null ? (UUID) existing.get("id") : null,
                    existing != null ? (String) existing.get("status") : null);
        }

        UUID inboundId = null;
        String shipmentStatus = "ACCEPTED";
        if ("pms.shipment.dispatched".equals(eventType)) {
            InboundOutcome outcome = handleShipmentDispatched(partner, correlationId, payload);
            inboundId = outcome.inboundShipmentId();
            shipmentStatus = outcome.status();
        } else if ("pms.shipment.cancelled".equals(eventType)) {
            InboundOutcome outcome = handleShipmentCancelled(payload);
            inboundId = outcome.inboundShipmentId();
            shipmentStatus = outcome.status();
        } else if (costSnapshotIngestionService != null && (
                "pms.cost.standard_revision.published".equals(eventType)
                        || "pms.cost.production_finalized".equals(eventType)
                        || "pms.cost.correction_published".equals(eventType))) {
            costSnapshotIngestionService.ingest(eventId, eventType, payload);
            shipmentStatus = "COST_SNAPSHOT_RECORDED";
        }

        jdbc.update("""
                update integration_inbox_event
                   set status = 'PROCESSED',
                       processed_at = now()
                 where event_id = ?""", eventId);

        return new InboundEventAck(eventId, false, eventType, "PROCESSED", inboundId, shipmentStatus);
    }

    private record InboundOutcome(UUID inboundShipmentId, String status) { }

    private InboundOutcome handleShipmentDispatched(AuthenticatedPartner partner,
                                                    UUID correlationId,
                                                    JsonNode payload) {
        UUID externalShipmentId = parseRequiredUuid(payload, "shipment_id");
        Map<String, Object> existing = findInboundByExternalId(externalShipmentId);
        if (existing != null) {
            return new InboundOutcome((UUID) existing.get("id"), (String) existing.get("status"));
        }

        String shipmentNo = requireText(payload, "shipment_no");
        String transferType = Optional.ofNullable(textOrNull(payload, "transfer_type"))
                .orElse("INTERNAL_SAME_ENTITY");
        String fromLeRef = textOrNull(payload, "from_legal_entity_ref");
        String toLeRef = textOrNull(payload, "to_legal_entity_ref");
        String factoryRef = textOrNull(payload, "factory_ref");
        String shipToCode = requireText(payload, "ship_to_code");
        String shipToName = textOrNull(payload, "ship_to_name");
        String carrierRef = textOrNull(payload, "carrier_ref");
        String vehicleRef = textOrNull(payload, "vehicle_ref");
        Instant dispatchedAt = parseOptionalInstant(payload, "dispatched_at");
        LocalDate dispatchDate = (dispatchedAt != null ? dispatchedAt : clock.instant())
                .atZone(ZoneOffset.UTC)
                .toLocalDate();

        UUID storeId = linkResolver.resolveStoreId(shipToCode, factoryRef).orElse(null);
        UUID toLegalEntityId = resolveLegalEntityId(toLeRef, storeId);

        Map<UUID, String> palletCodesById = new LinkedHashMap<>();
        String singlePalletCode = null;
        JsonNode palletsNode = payload.get("pallets");
        if (palletsNode != null && palletsNode.isArray()) {
            for (JsonNode p : palletsNode) {
                UUID pid = parseOptionalUuid(p, "pallet_id");
                String pCode = textOrNull(p, "pallet_code");
                if (pid != null && pCode != null) {
                    palletCodesById.put(pid, pCode);
                }
            }
            if (palletCodesById.size() == 1) {
                singlePalletCode = palletCodesById.values().iterator().next();
            }
        }

        JsonNode linesNode = payload.get("lines");
        if (linesNode == null || !linesNode.isArray() || linesNode.isEmpty()) {
            throw new BusinessRuleException("pms.shipment.dispatched payload must contain at least one line");
        }

        UUID inboundShipmentId = UUID.randomUUID();
        jdbc.update("""
                insert into inbound_shipment (
                    id, external_shipment_id, external_shipment_no, partner_id, partner_code,
                    factory_ref, ship_to_code, ship_to_name, store_id, status, discrepancy_flag,
                    transfer_type, from_legal_entity_ref, to_legal_entity_ref, to_legal_entity_id,
                    carrier_ref, vehicle_ref, dispatched_at, correlation_id
                ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, 'EXPECTED', 'NONE', ?, ?, ?, ?, ?, ?, ?, ?)""",
                inboundShipmentId,
                externalShipmentId,
                shipmentNo,
                partner.id(),
                partner.code(),
                factoryRef,
                shipToCode,
                shipToName,
                storeId,
                transferType,
                fromLeRef,
                toLeRef,
                toLegalEntityId,
                carrierRef,
                vehicleRef,
                dispatchedAt != null ? Timestamp.from(dispatchedAt) : null,
                correlationId);

        boolean hasUnmappedProduct = false;
        boolean hasMissingSerial = false;
        boolean hasDuplicateSerial = false;

        for (JsonNode ln : linesNode) {
            UUID externalLineId = parseRequiredUuid(ln, "line_id");
            int lineNo = ln.path("line_no").asInt(1);
            String itemCode = requireText(ln, "pms_item_code");
            String gtin = textOrNull(ln, "gtin");
            String lotNo = textOrNull(ln, "lot_no");
            Instant manufacturedAt = parseOptionalInstant(ln, "manufactured_at");
            Instant expiresAt = parseOptionalInstant(ln, "expires_at");
            String baseUom = Optional.ofNullable(textOrNull(ln, "base_uom")).orElse("EA");
            BigDecimal baseQty = decimalPositive(ln, "qty_base");

            UUID linePalletId = parseOptionalUuid(ln, "pallet_id");
            String palletCode = textOrNull(ln, "pallet_code");
            if (palletCode == null && linePalletId != null) {
                palletCode = palletCodesById.get(linePalletId);
            }
            if (palletCode == null) {
                palletCode = singlePalletCode;
            }

            List<String> serials = readStringArray(ln.get("serials"));
            Optional<ResolvedProductLink> linkOpt = linkResolver.resolveProductLink(
                    itemCode, gtin, factoryRef, storeId, dispatchDate);

            UUID variantId = null;
            UUID productLinkId = null;
            BigDecimal unitsPerBaseUom = BigDecimal.ONE;
            int qtyExpected;
            boolean serialRequired = false;
            String lineStatus;

            if (linkOpt.isEmpty()) {
                qtyExpected = Math.max(1, baseQty.setScale(0, RoundingMode.HALF_UP).intValue());
                lineStatus = "PENDING_MAPPING";
                hasUnmappedProduct = true;
            } else {
                ResolvedProductLink link = linkOpt.get();
                productLinkId = link.linkId();
                variantId = link.productVariantId();
                unitsPerBaseUom = BigDecimal.valueOf(link.qtyNumerator())
                        .divide(BigDecimal.valueOf(link.qtyDenominator()), 6, RoundingMode.HALF_UP);
                qtyExpected = Math.max(1, baseQty.multiply(unitsPerBaseUom)
                        .setScale(0, RoundingMode.HALF_UP).intValue());
                serialRequired = link.serialRequired();

                if (serialRequired && serials.size() != qtyExpected) {
                    lineStatus = "PENDING_SERIALS";
                    hasMissingSerial = true;
                } else if (hasAnyExistingSerial(serials)) {
                    lineStatus = "PENDING_SERIALS";
                    hasDuplicateSerial = true;
                } else {
                    lineStatus = "MAPPED";
                }
            }

            UUID lineId = UUID.randomUUID();
            jdbc.update("""
                    insert into inbound_shipment_line (
                        id, inbound_shipment_id, external_line_id, line_no,
                        pms_item_code, gtin, lot_no, manufactured_at, expires_at, pallet_code,
                        base_uom, base_qty, units_per_base_uom, qty_expected,
                        product_variant_id, product_link_id, serial_required, status
                    ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                    lineId,
                    inboundShipmentId,
                    externalLineId,
                    lineNo,
                    itemCode,
                    gtin,
                    lotNo,
                    manufacturedAt != null ? Timestamp.from(manufacturedAt) : null,
                    expiresAt != null ? Timestamp.from(expiresAt) : null,
                    palletCode,
                    baseUom,
                    baseQty,
                    unitsPerBaseUom,
                    qtyExpected,
                    variantId,
                    productLinkId,
                    serialRequired,
                    lineStatus);

            for (String serial : serials) {
                jdbc.update("""
                        insert into inbound_shipment_line_serial (id, line_id, serial_no, received)
                        values (?, ?, ?, false)
                        on conflict (line_id, serial_no) do nothing""",
                        UUID.randomUUID(), lineId, serial);
            }
        }

        String discrepancyFlag = computeDiscrepancyFlag(
                storeId == null, hasUnmappedProduct, hasMissingSerial, hasDuplicateSerial);
        jdbc.update("update inbound_shipment set discrepancy_flag = ?, updated_at = now() where id = ?",
                discrepancyFlag, inboundShipmentId);

        return new InboundOutcome(inboundShipmentId, "EXPECTED");
    }

    private InboundOutcome handleShipmentCancelled(JsonNode payload) {
        UUID externalShipmentId = parseRequiredUuid(payload, "shipment_id");
        Map<String, Object> existing = findInboundByExternalId(externalShipmentId);
        if (existing == null) {
            return new InboundOutcome(null, "IGNORED_UNKNOWN");
        }
        UUID id = (UUID) existing.get("id");
        String currentStatus = (String) existing.get("status");
        if ("EXPECTED".equals(currentStatus)) {
            jdbc.update("update inbound_shipment set status = 'CANCELLED', updated_at = now() where id = ?", id);
            return new InboundOutcome(id, "CANCELLED");
        }
        return new InboundOutcome(id, currentStatus);
    }

    static String computeDiscrepancyFlag(boolean unmappedLocation,
                                        boolean unmappedProduct,
                                        boolean missingSerial,
                                        boolean duplicateSerial) {
        if (unmappedLocation) {
            return "UNMAPPED_LOCATION";
        }
        if (duplicateSerial) {
            return "DUPLICATE_SERIAL";
        }
        if (missingSerial) {
            return "MISSING_SERIAL";
        }
        if (unmappedProduct) {
            return "UNMAPPED";
        }
        return "NONE";
    }

    private boolean hasAnyExistingSerial(List<String> serials) {
        for (String s : serials) {
            if (stockUnitRepository.existsByManufacturerSerial(s)) {
                return true;
            }
        }
        return false;
    }

    private Map<String, Object> findInboundByExternalId(UUID externalShipmentId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "select id, status from inbound_shipment where external_shipment_id = ?",
                externalShipmentId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private UUID resolveLegalEntityId(String toLegalEntityRef, UUID storeId) {
        if (toLegalEntityRef != null && !toLegalEntityRef.isBlank()) {
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "select id from legal_entity where upper(code) = upper(?)",
                    toLegalEntityRef.trim());
            if (!rows.isEmpty()) {
                return (UUID) rows.get(0).get("id");
            }
        }
        if (storeId != null) {
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "select legal_entity_id from store where id = ?",
                    storeId);
            if (!rows.isEmpty()) {
                return (UUID) rows.get(0).get("legal_entity_id");
            }
        }
        return null;
    }

    private static List<String> readStringArray(JsonNode node) {
        if (node == null || !node.isArray()) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (JsonNode n : node) {
            if (n.isTextual() && !n.asText().isBlank()) {
                out.add(n.asText().trim());
            }
        }
        return out;
    }

    private static BigDecimal decimalPositive(JsonNode node, String field) {
        JsonNode v = node.get(field);
        if (v == null || v.isNull()) {
            throw new BusinessRuleException(field + " is required");
        }
        BigDecimal bd;
        try {
            bd = v.decimalValue();
        } catch (Exception e) {
            throw new BusinessRuleException(field + " must be numeric");
        }
        if (bd.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessRuleException(field + " must be greater than zero");
        }
        return bd;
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
            return null;
        }
    }

    private static Instant parseOptionalInstant(JsonNode node, String field) {
        String raw = textOrNull(node, field);
        if (raw == null) {
            return null;
        }
        try {
            return Instant.parse(raw);
        } catch (Exception e) {
            return null;
        }
    }

    private static String requireText(JsonNode node, String field) {
        String val = textOrNull(node, field);
        if (val == null) {
            throw new BusinessRuleException(field + " is required");
        }
        return val;
    }

    private static String textOrNull(JsonNode node, String field) {
        if (node == null) {
            return null;
        }
        JsonNode val = node.get(field);
        if (val == null || val.isNull() || val.asText().isBlank()) {
            return null;
        }
        return val.asText().trim();
    }
}
