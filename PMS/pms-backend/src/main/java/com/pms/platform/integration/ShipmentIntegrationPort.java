package com.pms.platform.integration;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Inventory/shipment port implemented by com.pms.inventory without cross-schema coupling. */
public interface ShipmentIntegrationPort {

    record ShipmentLineSyncView(
            UUID lineId,
            int lineNo,
            String itemCode,
            String baseUom,
            BigDecimal qtyBase,
            BigDecimal receivedQtyBase,
            String lotNo,
            List<String> serials) { }

    record ShipmentPalletSyncView(UUID palletId, String palletCode) { }

    record ShipmentSyncView(
            UUID id,
            String no,
            UUID factoryId,
            String status,
            String transferType,
            String fromLegalEntityRef,
            String toLegalEntityRef,
            String shipToCode,
            Instant dispatchedAt,
            UUID correlationId,
            List<ShipmentPalletSyncView> pallets,
            List<ShipmentLineSyncView> lines) { }

    record PartnerReceiptLine(
            UUID lineId,
            BigDecimal qtyReceived,
            BigDecimal qtyRejected,
            BigDecimal qtyUnmapped,
            String varianceReason,
            List<String> serialsReceived) { }

    record PartnerReceiptCommand(
            UUID partnerId,
            String partnerCode,
            String receiverLegalEntityRef,
            String transferType,
            boolean intercompanyAcknowledged,
            List<PartnerReceiptLine> lines) { }

    record ReceiptSyncOutcome(
            UUID shipmentId,
            String shipmentNo,
            String shipmentStatus,
            boolean entityMismatch,
            List<Map<String, Object>> variances) { }

    Optional<ShipmentSyncView> findShipment(UUID shipmentId);

    ReceiptSyncOutcome applyPartnerReceipt(UUID shipmentId, UUID commandId, PartnerReceiptCommand command);
}
