package com.pms.qc;

import com.pms.qc.QcDtos.AttachmentResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** DTOs for Phase 4b: NCR, Rework Requests, and Recall Foundation. */
final class QcPhase4bDtos {

    private QcPhase4bDtos() { }

    // ------------------------------------------------------------ NCR & Rework
    record NcrCreateRequest(
            @NotNull UUID factoryId,
            UUID inspectionId,
            @NotNull UUID itemId,
            UUID lotId,
            @Size(max = 60) String lotNo,
            @NotNull @DecimalMin("0.0001") @Digits(integer = 14, fraction = 4) BigDecimal qty,
            @Size(max = 10) String uom,
            @NotBlank @Size(max = 200) String title,
            @Size(max = 1000) String description,
            @NotBlank @Size(max = 25) String disposition) { }

    record NcrUpdateRequest(
            @NotNull @DecimalMin("0.0001") @Digits(integer = 14, fraction = 4) BigDecimal qty,
            @Size(max = 10) String uom,
            @NotBlank @Size(max = 200) String title,
            @Size(max = 1000) String description,
            @NotBlank @Size(max = 25) String disposition) { }

    record NcrDecisionRequest(@Size(max = 500) String note) { }

    record NcrReasonRequest(@NotBlank @Size(max = 500) String reason) { }

    record NcrCloseRequest(@Size(max = 500) String closureNote) { }

    record ReworkStartRequest(UUID woId) { }

    record ReworkCompleteRequest(@Size(max = 500) String completionNote) { }

    record ReworkCancelRequest(@NotBlank @Size(max = 500) String reason) { }

    record ReworkResponse(
            UUID id,
            String no,
            UUID ncrId,
            String ncrNo,
            UUID factoryId,
            UUID woId,
            UUID itemId,
            String itemCode,
            String itemName,
            UUID lotId,
            String lotNo,
            BigDecimal qty,
            String uom,
            String instructions,
            String status,
            Instant startedAt,
            Instant completedAt,
            String completionNote,
            Instant createdAt) { }

    record NcrSummary(
            UUID id,
            String no,
            UUID factoryId,
            UUID inspectionId,
            UUID itemId,
            String itemCode,
            String itemName,
            UUID lotId,
            String lotNo,
            BigDecimal qty,
            String uom,
            String title,
            String disposition,
            String status,
            Instant createdAt) { }

    record NcrDetail(
            UUID id,
            String no,
            UUID factoryId,
            UUID inspectionId,
            UUID itemId,
            String itemCode,
            String itemName,
            UUID lotId,
            String lotNo,
            String lotStatus,
            BigDecimal qty,
            String uom,
            String title,
            String description,
            String disposition,
            String status,
            UUID createdBy,
            UUID submittedBy,
            Instant submittedAt,
            UUID approvedBy,
            Instant decidedAt,
            String decisionNote,
            UUID closedBy,
            Instant closedAt,
            String closureNote,
            Instant createdAt,
            boolean duplicate,
            List<ReworkResponse> reworks,
            List<AttachmentResponse> attachments) {
        NcrDetail asDuplicate() {
            return new NcrDetail(id, no, factoryId, inspectionId, itemId, itemCode, itemName, lotId, lotNo, lotStatus,
                    qty, uom, title, description, disposition, status, createdBy, submittedBy, submittedAt,
                    approvedBy, decidedAt, decisionNote, closedBy, closedAt, closureNote, createdAt, true, reworks, attachments);
        }
    }

    // ------------------------------------------------------------ Recall
    record RecallSubjectInput(
            @NotBlank @Size(max = 15) String subjectType,
            @NotNull UUID subjectId) { }

    record RecallCreateRequest(
            UUID factoryId,
            @NotBlank @Size(max = 12) String severity,
            @NotBlank @Size(max = 500) String reason,
            @Size(max = 1000) String scopeDescription,
            Boolean runTrace,
            @Valid List<RecallSubjectInput> subjects) { }

    record RecallQuarantineRequest(@Size(max = 500) String reason) { }

    record RecallFindingUpdateRequest(
            @NotBlank @Size(max = 15) String status,
            @Size(max = 30) String actionDocType,
            UUID actionDocId,
            @Size(max = 500) String note) { }

    record RecallCloseRequest(
            @NotBlank @Size(max = 500) String closureNote,
            Boolean force) { }

    record RecallSubjectResponse(UUID id, String subjectType, UUID subjectId, String subjectRef) { }

    record RecallFindingResponse(
            UUID id,
            UUID factoryId,
            String locationType,
            UUID locationId,
            String locationRef,
            UUID itemId,
            String itemCode,
            String itemName,
            UUID lotId,
            String lotNo,
            BigDecimal qty,
            String status,
            String actionDocType,
            UUID actionDocId,
            String note,
            Instant updatedAt) { }

    record RecallLogResponse(UUID id, Instant at, UUID actorId, String event, String note) { }

    record RecallSummary(
            UUID id,
            String no,
            UUID factoryId,
            String status,
            String severity,
            String reason,
            Instant openedAt,
            Instant closedAt,
            int subjectCount,
            int findingCount) { }

    record RecallDetail(
            UUID id,
            String no,
            UUID factoryId,
            String status,
            String severity,
            String reason,
            String scopeDescription,
            UUID openedBy,
            Instant openedAt,
            UUID closedBy,
            Instant closedAt,
            String closureNote,
            boolean duplicate,
            List<RecallSubjectResponse> subjects,
            List<RecallFindingResponse> findings,
            List<RecallLogResponse> logs) {
        RecallDetail asDuplicate() {
            return new RecallDetail(id, no, factoryId, status, severity, reason, scopeDescription,
                    openedBy, openedAt, closedBy, closedAt, closureNote, true, subjects, findings, logs);
        }
    }
}
