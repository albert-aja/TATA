package com.pms.approval;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Persistence abstraction for {@code approval.*} tables, keeping engine logic testable in pure unit tests. */
interface ApprovalStore {

    record PolicyRecord(
            UUID id,
            String docType,
            String name,
            int version,
            String status,
            String scopeType,
            UUID scopeId,
            boolean allowSameApprover,
            Instant validFrom,
            Instant validTo,
            Instant createdAt,
            Instant updatedAt,
            List<PolicyStepRecord> steps
    ) { }

    record PolicyStepRecord(
            UUID id,
            UUID policyId,
            int stepNo,
            String name,
            String mode,
            String approverPermission,
            String approverScopeRule,
            int minApprovals,
            Map<String, Object> condition,
            List<PolicyStepApproverRecord> approvers
    ) { }

    record PolicyStepApproverRecord(
            UUID id,
            UUID stepId,
            UUID staffProfileId,
            UUID roleId
    ) { }

    record RequestRecord(
            UUID id,
            UUID policyId,
            int policyVersion,
            String docType,
            UUID docId,
            String docNo,
            UUID factoryId,
            UUID warehouseId,
            UUID requestedBy,
            Instant requestedAt,
            String status,
            int currentStepNo,
            Map<String, Object> metrics,
            String resolutionNote,
            Instant resolvedAt,
            UUID commandId
    ) { }

    record RequestStepRecord(
            UUID id,
            UUID requestId,
            UUID policyStepId,
            int stepNo,
            String name,
            String mode,
            String approverPermission,
            String approverScopeRule,
            int minApprovals,
            String status,
            Instant activatedAt,
            Instant completedAt
    ) { }

    record DecisionRecord(
            UUID id,
            UUID requestStepId,
            UUID decidedBy,
            String decision,
            String reason,
            Instant decidedAt,
            String via,
            UUID commandId
    ) { }

    record DecisionLookup(
            UUID decisionId,
            UUID requestId,
            UUID requestStepId,
            UUID decidedBy,
            String decision
    ) { }

    record HistoryRecord(
            UUID id,
            UUID requestId,
            Instant at,
            UUID actorId,
            String event,
            String note,
            Map<String, Object> before,
            Map<String, Object> after
    ) { }

    // ------------------------------------------------------------ policies
    List<PolicyRecord> listPolicies(String docType, String status);

    Optional<PolicyRecord> findPolicy(UUID id);

    Optional<PolicyRecord> lockPolicy(UUID id);

    List<PolicyRecord> findActivePoliciesForDocType(String docType, Instant at);

    PolicyRecord insertPolicy(PolicyRecord policy, UUID actorId);

    PolicyRecord updatePolicyDraft(PolicyRecord policy, UUID actorId);

    void updatePolicyStatus(UUID id, String status, UUID actorId, Instant now);

    // ------------------------------------------------------------ requests & steps
    Optional<RequestRecord> findRequest(UUID id);

    Optional<RequestRecord> lockRequest(UUID id);

    Optional<RequestRecord> findRequestByCommandId(UUID commandId);

    Optional<RequestRecord> findPendingByDocumentForUpdate(String docType, UUID docId);

    List<RequestRecord> findByDocumentForUpdate(String docType, UUID docId);

    List<RequestRecord> findRequests(String docType, UUID docId, String status, int limit);

    List<RequestRecord> findPendingRequests(String docType, UUID factoryId, int limit);

    RequestRecord insertRequest(RequestRecord req);

    void updateRequestState(UUID requestId, String status, int currentStepNo, String resolutionNote, Instant resolvedAt);

    List<RequestStepRecord> findSteps(UUID requestId);

    void insertRequestSteps(List<RequestStepRecord> steps);

    void updateRequestStepState(UUID stepId, String status, Instant activatedAt, Instant completedAt);

    // ------------------------------------------------------------ decisions & history
    Optional<DecisionLookup> findDecisionByCommandId(UUID commandId);

    List<DecisionRecord> findDecisionsByRequest(UUID requestId);

    DecisionRecord insertDecision(DecisionRecord decision);

    List<HistoryRecord> findHistory(UUID requestId);

    void appendHistory(HistoryRecord history);

    List<PolicyStepApproverRecord> findStepApprovers(UUID policyStepId);
}
