package com.pms.qc;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** DTOs for Quality Core (defect codes, inspection plans, inspections, results, defects, attachments). */
final class QcDtos {

    private QcDtos() { }

    record QcPage<T>(List<T> items, long totalCount) { }

    // ------------------------------------------------------------ Defect codes
    record DefectCodeCreateRequest(
            @NotBlank @Size(max = 40) String code,
            @NotBlank @Size(max = 150) String name,
            @NotBlank @Size(max = 40) String category,
            @NotBlank @Size(max = 12) String defaultSeverity) { }

    record DefectCodeUpdateRequest(
            @NotBlank @Size(max = 150) String name,
            @NotBlank @Size(max = 40) String category,
            @NotBlank @Size(max = 12) String defaultSeverity,
            boolean active) { }

    record DefectCodeResponse(UUID id, String code, String name, String category, String defaultSeverity, boolean active) { }

    // ------------------------------------------------------------ Inspection plans
    record ChecklistItemRequest(
            @Min(1) int seq,
            @NotBlank @Size(max = 300) String description,
            @NotBlank @Size(max = 12) String checkType,
            @Digits(integer = 14, fraction = 4) BigDecimal specMin,
            @Digits(integer = 14, fraction = 4) BigDecimal specMax,
            @Size(max = 20) String uom,
            boolean critical,
            boolean required) { }

    record InspectionPlanCreateRequest(
            @NotBlank @Size(max = 40) String code,
            @NotBlank @Size(max = 180) String name,
            @NotBlank @Size(max = 15) String appliesTo,
            UUID itemId,
            UUID categoryId,
            Map<String, Object> samplingRule,
            @Size(max = 500) String description,
            @NotEmpty @Valid List<ChecklistItemRequest> checklistItems) { }

    record InspectionPlanUpdateRequest(
            @NotBlank @Size(max = 180) String name,
            Map<String, Object> samplingRule,
            @Size(max = 500) String description,
            @NotEmpty @Valid List<ChecklistItemRequest> checklistItems) { }

    record ChecklistItemResponse(UUID id, int seq, String description, String checkType,
                                 BigDecimal specMin, BigDecimal specMax, String uom,
                                 boolean critical, boolean required) { }

    record InspectionPlanSummary(UUID id, String code, String name, String appliesTo,
                                 UUID itemId, String itemCode, UUID categoryId, String categoryCode,
                                 int planVersion, String status, int itemCount, Instant updatedAt) { }

    record InspectionPlanDetail(UUID id, String code, String name, String appliesTo,
                                UUID itemId, String itemCode, String itemName,
                                UUID categoryId, String categoryCode, String categoryName,
                                Map<String, Object> samplingRule, int planVersion, String status,
                                String description, long version,
                                List<ChecklistItemResponse> checklistItems) { }

    // ------------------------------------------------------------ Inspections
    record InspectionCreateRequest(
            @NotNull UUID factoryId,
            @NotBlank @Size(max = 15) String inspectionType,
            UUID planId,
            @NotBlank @Size(max = 20) String subjectType,
            @NotNull UUID subjectId,
            @NotNull UUID itemId,
            UUID lotId,
            @Size(max = 60) String lotNo,
            @DecimalMin("0.0001") @Digits(integer = 14, fraction = 4) BigDecimal sampleQty,
            @Size(max = 10) String uom) { }

    record InspectionResultUpsertItem(
            @NotNull UUID checklistItemId,
            @Size(max = 500) String valueText,
            @Digits(integer = 14, fraction = 4) BigDecimal valueNumeric,
            @Size(max = 10) String result,
            @Size(max = 500) String note) { }

    record InspectionResultsUpsertRequest(@NotEmpty @Valid List<InspectionResultUpsertItem> results) { }

    record DefectCreateRequest(
            @NotNull UUID defectCodeId,
            @NotNull @DecimalMin("0.0001") @Digits(integer = 14, fraction = 4) BigDecimal qty,
            @Size(max = 12) String severity,
            @Size(max = 500) String note) { }

    record InspectionCompleteRequest(
            @NotBlank @Size(max = 15) String outcome,
            @Size(max = 500) String decisionNote,
            Boolean keepQuarantined,
            Instant extendExpiresAt) { }

    record InspectionChecklistEntry(UUID checklistItemId, int seq, String description, String checkType,
                                    BigDecimal specMin, BigDecimal specMax, String uom,
                                    boolean critical, boolean required,
                                    UUID resultId, String valueText, BigDecimal valueNumeric,
                                    String result, String note, UUID recordedBy, Instant recordedAt) { }

    record DefectResponse(UUID id, UUID defectCodeId, String defectCode, String defectName,
                          BigDecimal qty, String severity, String note, UUID recordedBy, Instant recordedAt) { }

    record AttachmentResponse(UUID id, String ownerType, UUID ownerId, String fileName, String contentType,
                              long sizeBytes, String sha256, Instant capturedAt, UUID capturedBy) { }

    record InspectionSummary(UUID id, String no, UUID factoryId, String inspectionType,
                             String subjectType, UUID subjectId,
                             UUID itemId, String itemCode, String itemName,
                             UUID lotId, String lotNo, String status,
                             String planCode, int planVersion,
                             Instant startedAt, Instant completedAt) { }

    record InspectionDetail(UUID id, String no, UUID factoryId,
                            UUID planId, String planCode, int planVersion,
                            String inspectionType, String subjectType, UUID subjectId,
                            UUID itemId, String itemCode, String itemName,
                            UUID lotId, String lotNo, String lotStatus, Instant lotExpiresAt,
                            BigDecimal sampleQty, String uom, String status,
                            UUID inspectorId, Instant startedAt, Instant completedAt,
                            String decisionNote, boolean duplicate,
                            List<InspectionChecklistEntry> checklist,
                            List<DefectResponse> defects,
                            List<AttachmentResponse> attachments) {
        InspectionDetail asDuplicate() {
            return new InspectionDetail(id, no, factoryId, planId, planCode, planVersion, inspectionType, subjectType, subjectId,
                    itemId, itemCode, itemName, lotId, lotNo, lotStatus, lotExpiresAt, sampleQty, uom, status,
                    inspectorId, startedAt, completedAt, decisionNote, true, checklist, defects, attachments);
        }
    }
}
