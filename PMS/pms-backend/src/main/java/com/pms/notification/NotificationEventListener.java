package com.pms.notification;

import com.pms.platform.events.ApprovalRequestedEvent;
import com.pms.platform.events.LotExpiredEvent;
import com.pms.platform.events.LotExpiringEvent;
import com.pms.platform.events.LowStockDetectedEvent;
import com.pms.platform.events.QcInspectionCompletedEvent;
import com.pms.platform.events.WorkOrderHeldEvent;
import com.pms.platform.scope.RecipientDirectory;
import java.util.Set;
import java.util.UUID;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Translates PMS domain events into in-app notifications scoped to granted staff (no external delivery). */
@Component
class NotificationEventListener {

    private final NotificationService service;
    private final RecipientDirectory recipients;

    NotificationEventListener(NotificationService service, RecipientDirectory recipients) {
        this.service = service;
        this.recipients = recipients;
    }

    @EventListener
    void onLowStock(LowStockDetectedEvent ev) {
        Set<UUID> targets = recipients.recipientsForFactoryPermission("INV_VIEW", ev.factoryId(), null);
        service.send(targets, ev.factoryId(), "LOW_STOCK",
                "Low stock: " + ev.itemCode(),
                ev.itemName() + " available stock (" + ev.availableQty() + " " + ev.baseUom()
                        + ") is at or below reorder point (" + ev.reorderPoint() + "). Suggested order: " + ev.suggestedQty() + ".",
                "REPLENISHMENT_SIGNAL", ev.signalId(),
                "LOW_STOCK:" + ev.factoryId() + ":" + ev.itemId());
    }

    @EventListener
    void onLotExpiring(LotExpiringEvent ev) {
        Set<UUID> targets = recipients.recipientsForFactoryPermission("INV_VIEW", ev.factoryId(), null);
        service.send(targets, ev.factoryId(), "LOT_EXPIRING",
                "Lot expiring soon: " + ev.lotNo(),
                "Lot " + ev.lotNo() + " of item " + ev.itemCode() + " expires at " + ev.expiresAt() + ".",
                "LOT", ev.lotId(),
                "LOT_EXPIRING:" + ev.factoryId() + ":" + ev.lotId());
    }

    @EventListener
    void onLotExpired(LotExpiredEvent ev) {
        Set<UUID> targets = recipients.recipientsForFactoryPermission("INV_VIEW", ev.factoryId(), null);
        service.send(targets, ev.factoryId(), "LOT_EXPIRED",
                "Lot expired: " + ev.lotNo(),
                "Lot " + ev.lotNo() + " of item " + ev.itemCode() + " expired at " + ev.expiresAt() + " and is blocked from issue.",
                "LOT", ev.lotId(),
                "LOT_EXPIRED:" + ev.factoryId() + ":" + ev.lotId());
    }

    @EventListener
    void onWorkOrderHeld(WorkOrderHeldEvent ev) {
        Set<UUID> targets = recipients.recipientsForFactoryPermission("WO_VIEW", ev.factoryId(), ev.actorId());
        service.send(targets, ev.factoryId(), "WO_ON_HOLD",
                "Work order on hold: " + ev.woNo(),
                "Work order " + ev.woNo() + " (" + ev.itemCode() + ") was placed on hold: " + ev.reason(),
                "WORK_ORDER", ev.woId(),
                "WO_ON_HOLD:" + ev.woId());
    }

    @EventListener
    void onApprovalRequested(ApprovalRequestedEvent ev) {
        Set<UUID> targets = ev.factoryId() != null
                ? recipients.recipientsForFactoryPermission(ev.requiredPermission(), ev.factoryId(), ev.submittedBy())
                : recipients.recipientsForOrgWidePermission(ev.requiredPermission(), ev.submittedBy());
        service.send(targets, ev.factoryId(), "APPROVAL_WAITING",
                "Approval waiting: " + ev.docRef(),
                ev.docType() + " " + ev.docRef() + " is submitted and waiting for your approval.",
                ev.docType(), ev.entityId(),
                "APPROVAL_WAITING:" + ev.docType() + ":" + ev.entityId());
    }

    @EventListener
    void onQcInspectionCompleted(QcInspectionCompletedEvent ev) {
        if (!"FAILED".equals(ev.status())) {
            return;
        }
        Set<UUID> targets = recipients.recipientsForFactoryPermission("QC_VIEW", ev.factoryId(), ev.actorId());
        String lotPart = ev.lotNo() != null && !ev.lotNo().isBlank() ? " (lot " + ev.lotNo() + ")" : "";
        String notePart = ev.decisionNote() != null && !ev.decisionNote().isBlank() ? ": " + ev.decisionNote() : "";
        service.send(targets, ev.factoryId(), "QC_FAILED",
                "QC inspection failed: " + ev.inspectionNo(),
                ev.inspectionType() + " QC inspection " + ev.inspectionNo() + " for " + ev.itemCode() + lotPart
                        + " failed" + notePart + ".",
                "QC_INSPECTION", ev.inspectionId(),
                "QC_FAILED:" + ev.inspectionId());
    }
}
