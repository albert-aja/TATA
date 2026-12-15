package com.pms.approval;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Public DTOs for the shared approval workflow API (`/api/v1/approvals` and `/api/v1/approval-policies`). */
public final class ApprovalDtos {

    private ApprovalDtos() {
    }

    public record ApprovalRequestSummary(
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
            String activeStepName,
            String activeStepMode,
            int approvalsSoFar,
            int minApprovals,
            Map<String, Object> metrics,
            String resolutionNote,
            Instant resolvedAt
    ) { }

    public record ApprovalDecisionResponse(
            UUID id,
            UUID decidedBy,
            String decision,
            String reason,
            Instant decidedAt,
            String via
    ) { }

    public record ApprovalStepResponse(
            UUID id,
            int stepNo,
            String name,
            String mode,
            String approverPermission,
            String approverScopeRule,
            int minApprovals,
            String status,
            Instant activatedAt,
            Instant completedAt,
            List<ApprovalDecisionResponse> decisions
    ) { }

    public record ApprovalHistoryResponse(
            UUID id,
            Instant at,
            UUID actorId,
            String event,
            String note,
            Map<String, Object> before,
            Map<String, Object> after
    ) { }

    public record ApprovalRequestResponse(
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
            List<ApprovalStepResponse> steps,
            List<ApprovalHistoryResponse> history
    ) { }

    public record ApprovalStepApproverResponse(
            UUID id,
            UUID staffProfileId,
            UUID roleId
    ) { }

    public record ApprovalPolicyStepResponse(
            UUID id,
            int stepNo,
            String name,
            String mode,
            String approverPermission,
            String approverScopeRule,
            int minApprovals,
            Map<String, Object> condition,
            List<ApprovalStepApproverResponse> approvers
    ) { }

    public record ApprovalPolicyResponse(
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
            List<ApprovalPolicyStepResponse> steps
    ) { }

    public record ApprovalStepApproverRequest(
            UUID staffProfileId,
            UUID roleId
    ) { }

    public record ApprovalPolicyStepRequest(
            @Min(1) int stepNo,
            @NotBlank @Size(max = 120) String name,
            @NotBlank String mode,
            @Size(max = 60) String approverPermission,
            @NotBlank String approverScopeRule,
            @Min(1) int minApprovals,
            Map<String, Object> condition,
            List<@Valid ApprovalStepApproverRequest> approvers
    ) { }

    public record ApprovalPolicyRequest(
            @NotBlank @Size(max = 40) String docType,
            @NotBlank @Size(max = 120) String name,
            @NotNull @Min(1) Integer version,
            String scopeType,
            UUID scopeId,
            boolean allowSameApprover,
            Instant validFrom,
            Instant validTo,
            @NotEmpty List<@Valid ApprovalPolicyStepRequest> steps
    ) { }

    public record ApprovalDecisionRequest(
            @Size(max = 500) String note,
            @Size(max = 10) String via
    ) { }

    public record ApprovalRejectRequest(
            @NotBlank @Size(max = 500) String reason,
            @Size(max = 10) String via
    ) { }
}
