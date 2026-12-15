package com.sms.integration;

import com.sms.common.web.BusinessRuleException;
import com.sms.common.web.ConflictException;
import com.sms.common.web.NotFoundException;
import com.sms.foundation.store.Store;
import com.sms.foundation.store.StoreRepository;
import com.sms.integration.IntegrationDtos.InboundShipmentDetail;
import com.sms.integration.IntegrationDtos.InboundShipmentLineDetail;
import com.sms.integration.IntegrationDtos.InboundShipmentSummary;
import com.sms.integration.IntegrationDtos.ReceiveInboundLineCommand;
import com.sms.integration.IntegrationDtos.ReceiveInboundShipmentRequest;
import com.sms.integration.IntegrationDtos.RejectInboundShipmentRequest;
import com.sms.integration.IntegrationDtos.RemapResult;
import com.sms.integration.PmsLinkResolver.ResolvedProductLink;
import com.sms.inventory.MovementType;
import com.sms.inventory.StockAvailability;
import com.sms.inventory.StockLocationType;
import com.sms.inventory.StockMovement;
import com.sms.inventory.StockMovementRepository;
import com.sms.inventory.StockUnit;
import com.sms.inventory.StockUnitRepository;
import com.sms.product.dto.ProductVariant;
import com.sms.product.repository.ProductVariantRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Manages store inspection and receipt of PMS-dispatched inbound shipments.
 * Expands received consumer quantities into discrete StockUnit rows + RECEIVING movements
 * and emits sms.goods.received / sms.goods.rejected facts in the same DB transaction.
 */
@Service
@RequiredArgsConstructor
public class InboundShipmentReceiptService {

    private static final Set<String> RECEIVABLE_STATUSES = Set.of("EXPECTED", "RECEIVING", "PARTIAL");

    private final JdbcTemplate jdbc;
    private final PmsLinkResolver linkResolver;
    private final IntegrationOutboxService outboxService;
    private final StoreRepository storeRepository;
    private final ProductVariantRepository variantRepository;
    private final StockUnitRepository stockUnitRepository;
    private final StockMovementRepository stockMovementRepository;
    private final Clock clock;

    @Transactional(readOnly = true)
    public List<InboundShipmentSummary> listShipments(UUID storeId, String status) {
        return jdbc.query("""
                select s.id, s.external_shipment_id, s.external_shipment_no, s.partner_code,
                       s.factory_ref, s.ship_to_code, s.ship_to_name, s.store_id,
                       st.code as store_code, st.name as store_name,
                       s.status, s.discrepancy_flag, s.transfer_type,
                       s.from_legal_entity_ref, s.to_legal_entity_ref,
                       s.intercompany_acknowledged, s.dispatched_at,
                       s.external_receipt_no, s.received_at,
                       coalesce((select count(*) from inbound_shipment_line l where l.inbound_shipment_id = s.id), 0) as line_count,
                       coalesce((select count(*) from inbound_shipment_line l where l.inbound_shipment_id = s.id and l.status in ('PENDING_MAPPING', 'PENDING_SERIALS')), 0) as unmapped_line_count
                  from inbound_shipment s
                  left join store st on st.id = s.store_id
                 where (? is null or s.store_id = cast(? as uuid))
                   and (? is null or s.status = ?)
                 order by coalesce(s.dispatched_at, s.created_at) desc""",
                (rs, rowNum) -> new InboundShipmentSummary(
                        UUID.fromString(rs.getString("id")),
                        UUID.fromString(rs.getString("external_shipment_id")),
                        rs.getString("external_shipment_no"),
                        rs.getString("partner_code"),
                        rs.getString("factory_ref"),
                        rs.getString("ship_to_code"),
                        rs.getString("ship_to_name"),
                        toUuid(rs.getString("store_id")),
                        rs.getString("store_code"),
                        rs.getString("store_name"),
                        rs.getString("status"),
                        rs.getString("discrepancy_flag"),
                        rs.getString("transfer_type"),
                        rs.getString("from_legal_entity_ref"),
                        rs.getString("to_legal_entity_ref"),
                        rs.getBoolean("intercompany_acknowledged"),
                        toInstant(rs.getTimestamp("dispatched_at")),
                        rs.getString("external_receipt_no"),
                        toInstant(rs.getTimestamp("received_at")),
                        rs.getInt("line_count"),
                        rs.getInt("unmapped_line_count")),
                storeId != null ? storeId.toString() : null,
                storeId != null ? storeId.toString() : null,
                status,
                status);
    }

    @Transactional(readOnly = true)
    public InboundShipmentDetail getShipmentDetail(UUID inboundShipmentId) {
        List<Map<String, Object>> headRows = jdbc.queryForList("""
                select s.*, st.code as store_code, st.name as store_name
                  from inbound_shipment s
                  left join store st on st.id = s.store_id
                 where s.id = ?""", inboundShipmentId);
        if (headRows.isEmpty()) {
            throw new NotFoundException("Inbound shipment not found: " + inboundShipmentId);
        }
        Map<String, Object> h = headRows.get(0);

        List<InboundShipmentLineDetail> lines = jdbc.query("""
                select l.*, pv.sku as variant_sku, pv.variant_name
                  from inbound_shipment_line l
                  left join product_variant pv on pv.id = l.product_variant_id
                 where l.inbound_shipment_id = ?
                 order by l.line_no""",
                (rs, rowNum) -> {
                    UUID lineId = UUID.fromString(rs.getString("id"));
                    List<String> serials = jdbc.queryForList(
                            "select serial_no from inbound_shipment_line_serial where line_id = ? order by serial_no",
                            String.class, lineId);
                    return new InboundShipmentLineDetail(
                            lineId,
                            UUID.fromString(rs.getString("external_line_id")),
                            rs.getInt("line_no"),
                            rs.getString("pms_item_code"),
                            rs.getString("gtin"),
                            rs.getString("lot_no"),
                            toInstant(rs.getTimestamp("manufactured_at")),
                            toInstant(rs.getTimestamp("expires_at")),
                            rs.getString("pallet_code"),
                            rs.getString("base_uom"),
                            rs.getBigDecimal("base_qty"),
                            rs.getBigDecimal("units_per_base_uom"),
                            rs.getInt("qty_expected"),
                            rs.getInt("qty_received"),
                            rs.getInt("qty_rejected"),
                            rs.getString("variance_reason"),
                            toUuid(rs.getString("product_variant_id")),
                            rs.getString("variant_sku"),
                            rs.getString("variant_name"),
                            toUuid(rs.getString("product_link_id")),
                            rs.getBoolean("serial_required"),
                            rs.getString("status"),
                            serials);
                },
                inboundShipmentId);

        int unmapped = (int) lines.stream()
                .filter(l -> "PENDING_MAPPING".equals(l.status()) || "PENDING_SERIALS".equals(l.status()))
                .count();

        InboundShipmentSummary summary = new InboundShipmentSummary(
                inboundShipmentId,
                (UUID) h.get("external_shipment_id"),
                (String) h.get("external_shipment_no"),
                (String) h.get("partner_code"),
                (String) h.get("factory_ref"),
                (String) h.get("ship_to_code"),
                (String) h.get("ship_to_name"),
                (UUID) h.get("store_id"),
                (String) h.get("store_code"),
                (String) h.get("store_name"),
                (String) h.get("status"),
                (String) h.get("discrepancy_flag"),
                (String) h.get("transfer_type"),
                (String) h.get("from_legal_entity_ref"),
                (String) h.get("to_legal_entity_ref"),
                Boolean.TRUE.equals(h.get("intercompany_acknowledged")),
                toInstant((Timestamp) h.get("dispatched_at")),
                (String) h.get("external_receipt_no"),
                toInstant((Timestamp) h.get("received_at")),
                lines.size(),
                unmapped);

        return new InboundShipmentDetail(
                summary,
                (String) h.get("carrier_ref"),
                (String) h.get("vehicle_ref"),
                (UUID) h.get("correlation_id"),
                (String) h.get("notes"),
                lines);
    }

    @Transactional
    public RemapResult remapShipment(UUID inboundShipmentId) {
        InboundShipmentDetail detail = getShipmentDetail(inboundShipmentId);
        InboundShipmentSummary head = detail.summary();
        if (!RECEIVABLE_STATUSES.contains(head.status())) {
            throw new BusinessRuleException("Cannot remap shipment in status " + head.status());
        }

        UUID storeId = head.storeId() != null
                ? head.storeId()
                : linkResolver.resolveStoreId(head.shipToCode(), head.factoryRef()).orElse(null);

        if (storeId != null && !storeId.equals(head.storeId())) {
            jdbc.update("""
                    update inbound_shipment
                       set store_id = ?,
                           to_legal_entity_id = coalesce(to_legal_entity_id, (select legal_entity_id from store where id = ?)),
                           updated_at = now()
                     where id = ?""", storeId, storeId, inboundShipmentId);
        }

        LocalDate asOf = (head.dispatchedAt() != null ? head.dispatchedAt() : clock.instant())
                .atZone(ZoneOffset.UTC).toLocalDate();

        int mappedCount = 0;
        int pendingMappingCount = 0;
        int pendingSerialCount = 0;
        boolean duplicateSerial = false;

        for (InboundShipmentLineDetail line : detail.lines()) {
            if ("RECEIVED".equals(line.status()) || "REJECTED".equals(line.status())) {
                mappedCount++;
                continue;
            }
            Optional<ResolvedProductLink> linkOpt = linkResolver.resolveProductLink(
                    line.pmsItemCode(), line.gtin(), head.factoryRef(), storeId, asOf);
            if (linkOpt.isEmpty()) {
                pendingMappingCount++;
                continue;
            }

            ResolvedProductLink link = linkOpt.get();
            BigDecimal unitsPerBase = BigDecimal.valueOf(link.qtyNumerator())
                    .divide(BigDecimal.valueOf(link.qtyDenominator()), 6, RoundingMode.HALF_UP);
            int expected = Math.max(1, line.baseQty().multiply(unitsPerBase)
                    .setScale(0, RoundingMode.HALF_UP).intValue());
            String newStatus = "MAPPED";
            if (link.serialRequired() && line.expectedSerials().size() != expected) {
                newStatus = "PENDING_SERIALS";
                pendingSerialCount++;
            } else if (hasDuplicateSerial(line.expectedSerials())) {
                newStatus = "PENDING_SERIALS";
                pendingSerialCount++;
                duplicateSerial = true;
            } else {
                mappedCount++;
            }

            jdbc.update("""
                    update inbound_shipment_line
                       set product_variant_id = ?,
                           product_link_id = ?,
                           units_per_base_uom = ?,
                           qty_expected = ?,
                           serial_required = ?,
                           status = ?,
                           updated_at = now()
                     where id = ?""",
                    link.productVariantId(), link.linkId(), unitsPerBase, expected,
                    link.serialRequired(), newStatus, line.id());
        }

        String discrepancy = IntegrationPartnerInboundService.computeDiscrepancyFlag(
                storeId == null, pendingMappingCount > 0, pendingSerialCount > 0 && !duplicateSerial, duplicateSerial);
        jdbc.update("update inbound_shipment set discrepancy_flag = ?, updated_at = now() where id = ?",
                discrepancy, inboundShipmentId);

        return new RemapResult(
                inboundShipmentId, discrepancy, storeId, mappedCount, pendingMappingCount, pendingSerialCount);
    }

    @Transactional
    public InboundShipmentDetail receiveShipment(UUID inboundShipmentId,
                                                 ReceiveInboundShipmentRequest req,
                                                 UUID actorEmployeeId) {
        InboundShipmentDetail detail = getShipmentDetail(inboundShipmentId);
        InboundShipmentSummary head = detail.summary();

        if (!RECEIVABLE_STATUSES.contains(head.status())) {
            throw new BusinessRuleException("Shipment cannot be received in status " + head.status());
        }
        if (head.storeId() == null) {
            throw new BusinessRuleException("Destination store is unmapped; map store location and remap before receiving");
        }
        if ("INTERCOMPANY".equalsIgnoreCase(head.transferType())
                && !Boolean.TRUE.equals(req.intercompanyAcknowledged())) {
            throw new BusinessRuleException("Intercompany transfer requires legal entity acknowledgement");
        }

        Store store = storeRepository.findById(head.storeId())
                .orElseThrow(() -> new NotFoundException("Store not found: " + head.storeId()));

        Map<UUID, InboundShipmentLineDetail> linesById = new LinkedHashMap<>();
        for (InboundShipmentLineDetail line : detail.lines()) {
            linesById.put(line.id(), line);
        }

        Instant now = clock.instant();
        String receiptNo = head.externalReceiptNo() != null
                ? head.externalReceiptNo()
                : "RCP-PMS-" + inboundShipmentId.toString().substring(0, 8).toUpperCase();

        List<Map<String, Object>> eventLines = new ArrayList<>();

        for (ReceiveInboundLineCommand cmd : req.lines()) {
            InboundShipmentLineDetail line = linesById.get(cmd.lineId());
            if (line == null) {
                throw new NotFoundException("Inbound shipment line not found: " + cmd.lineId());
            }
            if ("PENDING_MAPPING".equals(line.status()) && cmd.qtyReceived() > 0) {
                throw new BusinessRuleException("Line " + line.lineNo() + " (" + line.pmsItemCode()
                        + ") is PENDING_MAPPING; map product link and remap before receiving");
            }
            if (cmd.qtyReceived() == 0 && cmd.qtyRejected() == 0) {
                throw new BusinessRuleException("Line " + line.lineNo() + " must receive or reject at least 1 unit");
            }
            int remaining = line.qtyExpected() - line.qtyReceived() - line.qtyRejected();
            if (cmd.qtyReceived() + cmd.qtyRejected() > remaining && !"OVER".equalsIgnoreCase(cmd.varianceReason())) {
                throw new BusinessRuleException("Line " + line.lineNo() + " exceeds remaining expected qty (" + remaining + ")");
            }

            List<String> serialsToReceive = resolveSerialsForReceipt(line, cmd);
            if (cmd.qtyReceived() > 0) {
                ProductVariant variant = variantRepository.findById(line.productVariantId())
                        .orElseThrow(() -> new NotFoundException("Product variant not found: " + line.productVariantId()));
                createDiscreteUnitsForLine(head, line, store, variant, cmd.qtyReceived(), serialsToReceive, now);
            }

            int newReceived = line.qtyReceived() + cmd.qtyReceived();
            int newRejected = line.qtyRejected() + cmd.qtyRejected();
            String newLineStatus;
            if (newReceived + newRejected >= line.qtyExpected()) {
                newLineStatus = newReceived > 0 ? "RECEIVED" : "REJECTED";
            } else {
                newLineStatus = "PARTIAL";
            }

            jdbc.update("""
                    update inbound_shipment_line
                       set qty_received = ?,
                           qty_rejected = ?,
                           variance_reason = coalesce(?, variance_reason),
                           status = ?,
                           updated_at = now()
                     where id = ?""",
                    newReceived, newRejected, blankToNull(cmd.varianceReason()), newLineStatus, line.id());

            Map<String, Object> evLine = new LinkedHashMap<>();
            evLine.put("line_id", line.externalLineId());
            evLine.put("pms_item_code", line.pmsItemCode());
            evLine.put("qty_received", toBaseQty(cmd.qtyReceived(), line.unitsPerBaseUom()));
            evLine.put("qty_rejected", toBaseQty(cmd.qtyRejected(), line.unitsPerBaseUom()));
            evLine.put("qty_unmapped", BigDecimal.ZERO);
            evLine.put("variance_reason", blankToNull(cmd.varianceReason()));
            evLine.put("serials_received", serialsToReceive);
            eventLines.add(evLine);
        }

        // Recompute overall shipment status across all lines
        List<Map<String, Object>> lineStats = jdbc.queryForList(
                "select status, qty_received, qty_rejected, qty_expected from inbound_shipment_line where inbound_shipment_id = ?",
                inboundShipmentId);
        int sumReceived = 0;
        int sumRejected = 0;
        boolean anyUnfinished = false;
        for (Map<String, Object> ls : lineStats) {
            int rec = ((Number) ls.get("qty_received")).intValue();
            int rej = ((Number) ls.get("qty_rejected")).intValue();
            int exp = ((Number) ls.get("qty_expected")).intValue();
            sumReceived += rec;
            sumRejected += rej;
            if (rec + rej < exp) {
                anyUnfinished = true;
            }
        }
        String nextStatus = anyUnfinished ? "PARTIAL" : (sumReceived > 0 ? "RECEIVED" : "REJECTED");
        boolean icAck = Boolean.TRUE.equals(req.intercompanyAcknowledged()) || head.intercompanyAcknowledged();

        jdbc.update("""
                update inbound_shipment
                   set status = ?,
                       intercompany_acknowledged = ?,
                       external_receipt_no = ?,
                       received_by = ?,
                       received_at = ?,
                       notes = coalesce(?, notes),
                       updated_at = now()
                 where id = ?""",
                nextStatus, icAck, receiptNo, actorEmployeeId, Timestamp.from(now),
                blankToNull(req.notes()), inboundShipmentId);

        String eventType = "REJECTED".equals(nextStatus) ? "sms.goods.rejected" : "sms.goods.received";
        enqueueGoodsEvent(head, store, receiptNo, nextStatus, icAck, now, eventLines, eventType, detail.correlationId());

        return getShipmentDetail(inboundShipmentId);
    }

    @Transactional
    public InboundShipmentDetail rejectShipment(UUID inboundShipmentId,
                                                RejectInboundShipmentRequest req,
                                                UUID actorEmployeeId) {
        InboundShipmentDetail detail = getShipmentDetail(inboundShipmentId);
        InboundShipmentSummary head = detail.summary();
        if (!RECEIVABLE_STATUSES.contains(head.status())) {
            throw new BusinessRuleException("Shipment cannot be rejected in status " + head.status());
        }

        Instant now = clock.instant();
        String receiptNo = head.externalReceiptNo() != null
                ? head.externalReceiptNo()
                : "REJ-PMS-" + inboundShipmentId.toString().substring(0, 8).toUpperCase();

        List<Map<String, Object>> eventLines = new ArrayList<>();
        for (InboundShipmentLineDetail line : detail.lines()) {
            int remaining = Math.max(0, line.qtyExpected() - line.qtyReceived() - line.qtyRejected());
            if (remaining > 0) {
                jdbc.update("""
                        update inbound_shipment_line
                           set qty_rejected = qty_rejected + ?,
                               variance_reason = ?,
                               status = case when qty_received > 0 then 'RECEIVED' else 'REJECTED' end,
                               updated_at = now()
                         where id = ?""", remaining, req.reason().trim(), line.id());
            }
            Map<String, Object> evLine = new LinkedHashMap<>();
            evLine.put("line_id", line.externalLineId());
            evLine.put("pms_item_code", line.pmsItemCode());
            evLine.put("qty_received", BigDecimal.ZERO);
            evLine.put("qty_rejected", toBaseQty(remaining, line.unitsPerBaseUom()));
            evLine.put("qty_unmapped", BigDecimal.ZERO);
            evLine.put("variance_reason", req.reason().trim());
            evLine.put("serials_received", List.of());
            eventLines.add(evLine);
        }

        jdbc.update("""
                update inbound_shipment
                   set status = 'REJECTED',
                       external_receipt_no = ?,
                       received_by = ?,
                       received_at = ?,
                       notes = coalesce(?, notes),
                       updated_at = now()
                 where id = ?""",
                receiptNo, actorEmployeeId, Timestamp.from(now), blankToNull(req.notes()), inboundShipmentId);

        Store store = head.storeId() != null ? storeRepository.findById(head.storeId()).orElse(null) : null;
        enqueueGoodsEvent(head, store, receiptNo, "REJECTED", head.intercompanyAcknowledged(),
                now, eventLines, "sms.goods.rejected", detail.correlationId());

        return getShipmentDetail(inboundShipmentId);
    }

    private List<String> resolveSerialsForReceipt(InboundShipmentLineDetail line, ReceiveInboundLineCommand cmd) {
        if (cmd.qtyReceived() == 0) {
            return List.of();
        }
        List<String> provided = cmd.serialsReceived() != null
                ? cmd.serialsReceived().stream().filter(s -> s != null && !s.isBlank()).map(String::trim).toList()
                : List.of();

        List<String> chosen;
        if (!provided.isEmpty()) {
            chosen = provided;
        } else {
            chosen = jdbc.queryForList("""
                    select serial_no
                      from inbound_shipment_line_serial
                     where line_id = ? and received = false
                     order by serial_no""",
                    String.class, line.id());
        }

        if (line.serialRequired() && chosen.size() != cmd.qtyReceived()) {
            throw new BusinessRuleException("Line " + line.lineNo() + " requires "
                    + cmd.qtyReceived() + " serial numbers (got " + chosen.size() + ")");
        }
        for (String serial : chosen) {
            if (stockUnitRepository.existsByManufacturerSerial(serial)) {
                throw new ConflictException("Duplicate manufacturer serial already exists in store stock: " + serial);
            }
        }
        return chosen.size() > cmd.qtyReceived() ? chosen.subList(0, cmd.qtyReceived()) : chosen;
    }

    private void createDiscreteUnitsForLine(InboundShipmentSummary head,
                                            InboundShipmentLineDetail line,
                                            Store store,
                                            ProductVariant variant,
                                            int qtyReceived,
                                            List<String> serials,
                                            Instant occurredAt) {
        int startIndex = line.qtyReceived();
        for (int i = 0; i < qtyReceived; i++) {
            String serial = i < serials.size() ? serials.get(i) : null;

            StockUnit unit = new StockUnit();
            unit.setProductVariant(variant);
            unit.setCurrentStore(store);
            unit.setLocationType(StockLocationType.WAREHOUSE);
            unit.setAvailabilityStatus(StockAvailability.AVAILABLE);
            unit.setSourceSystem("PMS");
            unit.setExternalShipmentId(head.externalShipmentId());
            unit.setExternalShipmentLineId(line.externalLineId());
            unit.setExternalShipmentUnitIndex(startIndex + i);
            unit.setExternalPalletCode(line.palletCode());
            unit.setExternalLotNo(line.lotNo());
            unit.setExternalSerialNo(serial);
            unit.setExternalItemCode(line.pmsItemCode());
            unit.setExternalFactoryRef(head.factoryRef());
            if (line.serialRequired() || serial != null) {
                unit.setManufacturerSerial(serial);
            }
            unit.setNotes("Inbound PMS shipment " + head.externalShipmentNo());
            unit = stockUnitRepository.save(unit);

            StockMovement mv = new StockMovement();
            mv.setMovementType(MovementType.RECEIVING);
            mv.setStockUnit(unit);
            mv.setQuantity(1);
            mv.setToStore(store);
            mv.setToLocationType(StockLocationType.WAREHOUSE);
            mv.setReferenceType("PMS_INBOUND_SHIPMENT");
            mv.setReferenceId(head.id());
            mv.setOccurredAt(occurredAt);
            mv.setNotes("Received from PMS shipment " + head.externalShipmentNo()
                    + (line.lotNo() != null ? " / lot " + line.lotNo() : ""));
            stockMovementRepository.save(mv);

            if (serial != null) {
                jdbc.update("""
                        update inbound_shipment_line_serial
                           set received = true, stock_unit_id = ?
                         where line_id = ? and serial_no = ?""",
                        unit.getId(), line.id(), serial);
            }
        }
    }

    private void enqueueGoodsEvent(InboundShipmentSummary head,
                                   Store store,
                                   String receiptNo,
                                   String status,
                                   boolean intercompanyAcknowledged,
                                   Instant receivedAt,
                                   List<Map<String, Object>> eventLines,
                                   String eventType,
                                   UUID correlationId) {
        String receiverLocRef = store != null ? store.getCode() : head.shipToCode();
        String receiverLeRef = resolveLegalEntityCode(store != null ? store.getLegalEntityId() : null);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("shipment_id", head.externalShipmentId());
        payload.put("external_receipt_id", head.id());
        payload.put("external_receipt_no", receiptNo);
        payload.put("receiver_location_ref", receiverLocRef);
        payload.put("receiver_legal_entity_ref", receiverLeRef);
        payload.put("transfer_type", head.transferType());
        payload.put("received_at", receivedAt.toString());
        payload.put("intercompany_acknowledged", intercompanyAcknowledged);
        payload.put("status", status);
        payload.put("lines", eventLines);

        outboxService.enqueue(
                head.partnerCode(),
                eventType,
                1,
                "inbound_shipment",
                head.externalShipmentId(),
                1,
                correlationId != null ? correlationId : head.id(),
                payload);
    }

    private String resolveLegalEntityCode(UUID legalEntityId) {
        if (legalEntityId == null) {
            return null;
        }
        List<String> codes = jdbc.queryForList(
                "select code from legal_entity where id = ?",
                String.class, legalEntityId);
        return codes.isEmpty() ? null : codes.get(0);
    }

    private boolean hasDuplicateSerial(List<String> serials) {
        for (String s : serials) {
            if (stockUnitRepository.existsByManufacturerSerial(s)) {
                return true;
            }
        }
        return false;
    }

    private static BigDecimal toBaseQty(int consumerUnits, BigDecimal unitsPerBaseUom) {
        if (consumerUnits <= 0) {
            return BigDecimal.ZERO;
        }
        BigDecimal divisor = unitsPerBaseUom == null || unitsPerBaseUom.compareTo(BigDecimal.ZERO) <= 0
                ? BigDecimal.ONE
                : unitsPerBaseUom;
        return BigDecimal.valueOf(consumerUnits).divide(divisor, 4, RoundingMode.HALF_UP);
    }

    private static UUID toUuid(String raw) {
        return raw == null || raw.isBlank() ? null : UUID.fromString(raw);
    }

    private static Instant toInstant(Timestamp ts) {
        return ts == null ? null : ts.toInstant();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
