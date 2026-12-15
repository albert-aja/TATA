package com.pms.inventory;

import com.pms.approval.ApprovalOutcomeHandler;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
class StockCountApprovalHandler implements ApprovalOutcomeHandler {

    private final StockCountService service;

    StockCountApprovalHandler(StockCountService service) {
        this.service = service;
    }

    @Override
    public boolean supports(String docType) {
        return "STOCK_COUNT".equals(docType);
    }

    @Override
    public void onApproved(UUID docId, UUID decidedBy, String note) {
        service.completeApproval(docId, decidedBy, note, null);
    }

    @Override
    public void onApproved(UUID docId, UUID decidedBy, String note, UUID commandId) {
        service.completeApproval(docId, decidedBy, note, commandId);
    }

    @Override
    public void onRejected(UUID docId, UUID decidedBy, String reason) {
        service.completeRejection(docId, decidedBy, reason);
    }

    @Override
    public void onCancelled(UUID docId, UUID actorId) {
        service.completeCancellation(docId, actorId);
    }
}
