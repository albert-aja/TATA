package com.pms.inventory;

import com.pms.approval.ApprovalOutcomeHandler;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
class AdjustmentApprovalHandler implements ApprovalOutcomeHandler {

    private final AdjustmentService service;

    AdjustmentApprovalHandler(AdjustmentService service) {
        this.service = service;
    }

    @Override
    public boolean supports(String docType) {
        return "ADJUSTMENT".equals(docType);
    }

    @Override
    public void onApproved(UUID docId, UUID decidedBy, String note) {
        service.completeApproval(docId, decidedBy, note);
    }

    @Override
    public void onRejected(UUID docId, UUID decidedBy, String reason) {
        service.completeRejection(docId, decidedBy, reason);
    }

    @Override
    public void onCancelled(UUID docId, UUID actorId) {
        service.completeCancellation(docId);
    }
}
