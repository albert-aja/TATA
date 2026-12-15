package com.pms.inventory;

import com.pms.platform.integration.ShipmentIntegrationPort;
import com.pms.platform.web.NotFoundException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Inventory module adapter exposing shipment sync & partner receipt application without breaking inv.* ownership. */
@Component
@Transactional
class ShipmentIntegrationPortAdapter implements ShipmentIntegrationPort {

    private final ShipmentService shipments;

    ShipmentIntegrationPortAdapter(ShipmentService shipments) {
        this.shipments = shipments;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<ShipmentSyncView> findShipment(UUID shipmentId) {
        try {
            ShipmentDetailResponse d = shipments.findDetailInternal(shipmentId);
            return Optional.of(new ShipmentSyncView(
                    d.id(),
                    d.no(),
                    d.factoryId(),
                    d.status().name(),
                    d.transferType().name(),
                    d.fromLegalEntityRef(),
                    d.toLegalEntityRef(),
                    d.shipToCode(),
                    d.dispatchedAt(),
                    d.correlationId(),
                    d.pallets().stream()
                            .map(p -> new ShipmentPalletSyncView(p.palletId(), p.palletCode()))
                            .toList(),
                    d.lines().stream()
                            .map(l -> new ShipmentLineSyncView(
                                    l.id(), l.lineNo(), l.itemCode(), l.baseUom(),
                                    l.qtyBase(), l.receivedQtyBase(), l.lotNo(), l.serials()))
                            .toList()));
        } catch (NotFoundException e) {
            return Optional.empty();
        }
    }

    @Override
    public ReceiptSyncOutcome applyPartnerReceipt(UUID shipmentId, UUID commandId, PartnerReceiptCommand cmd) {
        ShipmentDetailResponse ship = shipments.findDetailInternal(shipmentId);

        boolean entityMismatch = false;
        List<Map<String, Object>> variances = new ArrayList<>();

        if (cmd.transferType() != null && !cmd.transferType().isBlank()
                && !cmd.transferType().trim().equalsIgnoreCase(ship.transferType().name())) {
            entityMismatch = true;
            variances.add(Map.of(
                    "reason", "ENTITY_MISMATCH",
                    "detail", "Transfer type mismatch: expected " + ship.transferType() + ", got " + cmd.transferType()));
        }
        if (cmd.receiverLegalEntityRef() != null && !cmd.receiverLegalEntityRef().isBlank()
                && ship.toLegalEntityRef() != null && !ship.toLegalEntityRef().isBlank()
                && !cmd.receiverLegalEntityRef().trim().equalsIgnoreCase(ship.toLegalEntityRef())) {
            entityMismatch = true;
            variances.add(Map.of(
                    "reason", "ENTITY_MISMATCH",
                    "detail", "Legal entity mismatch: expected " + ship.toLegalEntityRef() + ", got " + cmd.receiverLegalEntityRef()));
        }

        Map<UUID, ShipmentLineResponse> byLine = new LinkedHashMap<>();
        for (ShipmentLineResponse l : ship.lines()) {
            byLine.put(l.id(), l);
        }

        List<ReceiveLineInput> receiveInputs = new ArrayList<>();
        List<PartnerReceiptLine> inLines = cmd.lines() == null ? List.of() : cmd.lines();
        for (PartnerReceiptLine pl : inLines) {
            ShipmentLineResponse target = byLine.get(pl.lineId());
            if (target == null) {
                Map<String, Object> v = new LinkedHashMap<>();
                v.put("lineId", pl.lineId());
                v.put("reason", "UNKNOWN_LINE");
                variances.add(v);
                continue;
            }
            BigDecimal remaining = target.qtyBase().subtract(target.receivedQtyBase());
            BigDecimal rec = pl.qtyReceived() == null ? BigDecimal.ZERO : pl.qtyReceived();
            BigDecimal rej = pl.qtyRejected() == null ? BigDecimal.ZERO : pl.qtyRejected();
            BigDecimal unmapped = pl.qtyUnmapped() == null ? BigDecimal.ZERO : pl.qtyUnmapped();

            boolean hasLineVariance = rej.signum() > 0 || unmapped.signum() > 0
                    || rec.compareTo(remaining) != 0 || (pl.varianceReason() != null && !pl.varianceReason().isBlank());
            if (hasLineVariance) {
                Map<String, Object> v = new LinkedHashMap<>();
                v.put("lineId", target.id());
                v.put("lineNo", target.lineNo());
                v.put("itemCode", target.itemCode());
                v.put("expectedRemainingQtyBase", remaining);
                v.put("qtyReceived", rec);
                v.put("qtyRejected", rej);
                v.put("qtyUnmapped", unmapped);
                v.put("reason", pl.varianceReason() != null && !pl.varianceReason().isBlank()
                        ? pl.varianceReason()
                        : (rec.compareTo(remaining) < 0 ? "SHORT" : rec.compareTo(remaining) > 0 ? "OVER" : "DISCREPANCY"));
                variances.add(v);
            }

            if (!entityMismatch && rec.signum() > 0 && rec.compareTo(remaining) <= 0) {
                receiveInputs.add(new ReceiveLineInput(target.id(), rec, pl.serialsReceived()));
            }
        }

        if (!receiveInputs.isEmpty()
                && (ship.status() == ShipmentStatus.DISPATCHED || ship.status() == ShipmentStatus.RECEIVED_PARTIAL)) {
            shipments.confirmReceiptInternal(shipmentId, new ConfirmReceiptRequest(receiveInputs), commandId, cmd.partnerId());
        }

        ShipmentDetailResponse afterReceipt = shipments.findDetailInternal(shipmentId);
        if (cmd.intercompanyAcknowledged()
                && afterReceipt.transferType() == TransferType.INTERCOMPANY
                && afterReceipt.intercompanyAckAt() == null
                && (afterReceipt.status() == ShipmentStatus.DISPATCHED
                || afterReceipt.status() == ShipmentStatus.RECEIVED_PARTIAL
                || afterReceipt.status() == ShipmentStatus.RECEIVED_FULL)) {
            shipments.acknowledgeIntercompanyInternal(
                    shipmentId,
                    new IntercompanyAckRequest("Partner ack: " + cmd.partnerCode()),
                    cmd.partnerId());
        }

        ShipmentDetailResponse finalShip = shipments.findDetailInternal(shipmentId);
        return new ReceiptSyncOutcome(
                finalShip.id(),
                finalShip.no(),
                finalShip.status().name(),
                entityMismatch,
                variances);
    }
}
