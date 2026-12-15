package com.pms.approval;

import java.util.Map;
import java.util.UUID;

/** Submission payload passed from business modules into {@link ApprovalService#submit}. */
public record ApprovalSubmitCommand(
        String docType,
        UUID docId,
        String docNo,
        UUID factoryId,
        UUID warehouseId,
        UUID requestedBy,
        Map<String, Object> metrics,
        UUID commandId
) {
    public ApprovalSubmitCommand {
        metrics = metrics == null ? Map.of() : Map.copyOf(metrics);
    }
}
