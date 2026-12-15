package com.pms.approval;

import java.util.UUID;

/**
 * Implemented by domain modules whose documents participate in shared approval workflows.
 * Implementations are invoked synchronously inside the approval decision database transaction
 * so any downstream validation/posting failure rolls back the approval decision cleanly.
 */
public interface ApprovalOutcomeHandler {

    boolean supports(String docType);

    void onApproved(UUID docId, UUID decidedBy, String note);

    default void onApproved(UUID docId, UUID decidedBy, String note, UUID commandId) {
        onApproved(docId, decidedBy, note);
    }

    void onRejected(UUID docId, UUID decidedBy, String reason);

    default void onCancelled(UUID docId, UUID actorId) {
    }
}
