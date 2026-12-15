package com.pms.approval;

import com.pms.approval.ApprovalDtos.ApprovalRequestResponse;
import com.pms.approval.ApprovalDtos.ApprovalRequestSummary;
import java.util.List;
import java.util.UUID;

/** Public entry point for shared approval requests used by business modules and approval REST endpoints. */
public interface ApprovalService {

    ApprovalRequestResponse submit(ApprovalSubmitCommand command);

    ApprovalRequestResponse approve(UUID requestId, String note, String via, UUID commandId);

    ApprovalRequestResponse reject(UUID requestId, String reason, String via, UUID commandId);

    ApprovalRequestResponse cancel(UUID requestId, String note);

    ApprovalRequestResponse approveByDocument(String docType, UUID docId, String note, String via, UUID commandId);

    ApprovalRequestResponse rejectByDocument(String docType, UUID docId, String reason, String via, UUID commandId);

    void cancelByDocumentIfPending(String docType, UUID docId, String note);

    List<ApprovalRequestSummary> inbox(String docType, UUID factoryId, int limit);

    List<ApprovalRequestSummary> list(String docType, UUID docId, String status, int limit);

    ApprovalRequestResponse get(UUID requestId);
}
