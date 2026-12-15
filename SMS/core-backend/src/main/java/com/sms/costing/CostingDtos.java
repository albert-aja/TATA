package com.sms.costing;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Request and response records for Phase 6c cost snapshots, margin analytics, and price approval. */
public final class CostingDtos {

    private CostingDtos() { }

    public record CostElementBreakdownDto(String element, BigDecimal amountPerBaseUom) { }

    public record CostSnapshotDto(
            UUID id,
            UUID eventId,
            UUID sourceCostRef,
            int costVersion,
            String costType,
            String recordKind,
            String scope,
            String legalEntityRef,
            String factoryRef,
            String pmsItemCode,
            String gtin,
            String lotNo,
            String serialNo,
            Instant manufacturedAt,
            String baseUom,
            String currency,
            BigDecimal costPerBaseUom,
            BigDecimal qtyBasis,
            LocalDate effectiveFrom,
            UUID standardRevisionRef,
            Integer supersedesVersion,
            String reasonCode,
            BigDecimal varianceTotal,
            String contentHash,
            Instant publishedAt,
            Instant receivedAt,
            List<CostElementBreakdownDto> elements) { }

    public record CostReconciliationAlertDto(
            UUID id,
            String partnerCode,
            UUID sourceCostRef,
            Integer costVersion,
            String factoryRef,
            String alertType,
            String details,
            String status,
            Instant detectedAt,
            Instant resolvedAt) { }

    public record CostDigestReconcileRequest(
            @NotBlank @Size(max = 40) String partnerCode,
            @Size(max = 40) String factoryRef,
            Instant from) { }

    public record CostDigestReconcileResult(
            int digestCount,
            int alertsCreated,
            List<CostReconciliationAlertDto> openAlerts) { }

    public record UnitCostBasisDto(
            UUID stockUnitId,
            String origin,
            String costType,
            String costStatus,
            String estimateBasis,
            BigDecimal amountPerSalesUnit,
            String currency,
            String source,
            UUID sourceRef,
            Integer sourceVersion,
            LocalDate asOf) { }

    public record ForwardCostReferenceDto(
            String basisKind,
            String costStatus,
            BigDecimal amountPerSalesUnit,
            String currency,
            UUID sourceRef,
            Integer sourceVersion,
            LocalDate effectiveDate) { }

    public record OpeningCostEntryDto(
            UUID id,
            UUID stockUnitId,
            String factoryRef,
            String pmsItemCode,
            String lotNo,
            UUID productVariantId,
            String variantSku,
            int qty,
            BigDecimal amountPerUnit,
            String currency,
            String costOrigin,
            String costStatus,
            String estimateBasis,
            LocalDate asOf,
            String evidenceRef,
            String reason,
            UUID enteredBy,
            Instant enteredAt,
            UUID approvedBy,
            Instant approvedAt,
            String state) { }

    public record CreateOpeningCostRequest(
            UUID stockUnitId,
            @Size(max = 40) String factoryRef,
            @Size(max = 60) String pmsItemCode,
            @Size(max = 60) String lotNo,
            @NotNull UUID productVariantId,
            @Min(1) Integer qty,
            @NotNull @DecimalMin("0") BigDecimal amountPerUnit,
            @Size(min = 3, max = 3) String currency,
            @NotBlank String costOrigin,
            @NotBlank String costStatus,
            String estimateBasis,
            LocalDate asOf,
            @Size(max = 200) String evidenceRef,
            @NotBlank @Size(max = 200) String reason) { }

    public record DecisionRequest(boolean approve, @Size(max = 200) String reason) { }

    public record PurchaseCostReferenceDto(
            UUID id,
            UUID productVariantId,
            String variantSku,
            UUID supplierId,
            BigDecimal unitCost,
            String currency,
            LocalDate effectiveFrom,
            String source,
            String sourceRef,
            String status,
            UUID preparedBy,
            UUID approvedBy,
            Instant approvedAt,
            String contentHash) { }

    public record CreatePurchaseCostReferenceRequest(
            @NotNull UUID productVariantId,
            UUID supplierId,
            @NotNull @DecimalMin("0") BigDecimal unitCost,
            @Size(min = 3, max = 3) String currency,
            LocalDate effectiveFrom,
            @NotBlank String source,
            @Size(max = 100) String sourceRef) { }

    public record MarginRecordDto(
            UUID id,
            UUID stockUnitId,
            String lotRef,
            UUID salesOrderItemId,
            UUID sellerLegalEntityId,
            UUID storeId,
            String storeCode,
            Instant recordedAt,
            String recognitionEvent,
            String costOrigin,
            String costType,
            String costStatus,
            String estimateBasis,
            UUID costSnapshotId,
            Integer costSnapshotVersion,
            BigDecimal costAmount,
            String costCurrency,
            BigDecimal grossPrice,
            BigDecimal financingComponent,
            BigDecimal netPrice,
            String priceCurrency,
            UUID fulfillmentRef,
            BigDecimal grossMarginAmount,
            BigDecimal grossMarginPct,
            BigDecimal markupPct,
            UUID supersedesId,
            String adjustmentReason) { }

    public record ProfitabilityReportDto(
            String viewMode,
            long totalUnits,
            long knownCostUnits,
            long estimatedCostUnits,
            long uncostedUnits,
            BigDecimal totalNetRevenueKnown,
            BigDecimal totalCostKnown,
            BigDecimal totalGrossMarginKnown,
            BigDecimal knownMarginPct,
            BigDecimal totalIndicativeMargin) { }

    public record ThresholdBandInput(
            @Min(1) int bandNo,
            BigDecimal lowerPct,
            BigDecimal upperPct,
            @NotBlank String action,
            @Size(max = 60) String workflowCode) { }

    public record CreateMarginPolicyRequest(
            @NotBlank @Size(max = 120) String name,
            @NotBlank String scopeType,
            UUID scopeRef,
            String costOrigin,
            String onUnknownCost,
            LocalDate effectiveFrom,
            Integer precedence,
            @NotEmpty List<@Valid ThresholdBandInput> bands) { }

    public record MarginThresholdBandDto(
            UUID id,
            int bandNo,
            BigDecimal lowerPct,
            BigDecimal upperPct,
            String action,
            String workflowCode) { }

    public record MarginThresholdPolicyDto(
            UUID id,
            String name,
            String scopeType,
            UUID scopeRef,
            String costOrigin,
            String metric,
            String onUnknownCost,
            LocalDate effectiveFrom,
            String status,
            int version,
            int precedence,
            UUID preparedBy,
            UUID approvedBy,
            Instant approvedAt,
            String contentHash,
            List<MarginThresholdBandDto> bands) { }

    public record OpenPriceApprovalCaseRequest(
            @NotNull UUID salesOrderId,
            @Size(max = 250) String notes) { }

    public record PriceApprovalLineDto(
            UUID id,
            int evaluationNo,
            UUID salesOrderItemId,
            UUID productVariantId,
            int qty,
            int paymentTermMonths,
            BigDecimal referencePrice,
            BigDecimal finalPrice,
            BigDecimal financingComponent,
            BigDecimal productNetPrice,
            String priceCurrency,
            String costBasisKind,
            BigDecimal costAmount,
            String costCurrency,
            String costStatus,
            UUID costSourceRef,
            Integer costSourceVersion,
            BigDecimal grossMarginAmount,
            BigDecimal grossMarginPct,
            BigDecimal markupPct,
            UUID thresholdPolicyId,
            Integer thresholdPolicyVersion,
            Integer bandNo,
            String lineResult,
            String reasonsJson) {

        public PriceApprovalLineDto redacted() {
            return new PriceApprovalLineDto(
                    id, evaluationNo, salesOrderItemId, productVariantId, qty, paymentTermMonths,
                    referencePrice, finalPrice, financingComponent, productNetPrice, priceCurrency,
                    "REDACTED", null, null, costStatus, null, null,
                    null, null, null, null, null, null,
                    lineResult, "[\"MARGIN_VIEW_REQUIRED\"]");
        }
    }

    public record PriceApprovalEventDto(
            UUID id,
            int seq,
            String eventType,
            UUID actorId,
            Instant at,
            String detailsJson) { }

    public record PriceApprovalCaseResponse(
            UUID id,
            String caseNo,
            UUID salesOrderId,
            UUID storeId,
            String status,
            List<String> triggerReasons,
            String workflowCode,
            UUID approvalRequestId,
            int evaluationNo,
            Instant validUntil,
            UUID submittedBy,
            Instant submittedAt,
            Instant decidedAt,
            boolean marginDetailsRedacted,
            List<PriceApprovalLineDto> lines,
            List<PriceApprovalEventDto> events) {

        public PriceApprovalCaseResponse redacted() {
            return new PriceApprovalCaseResponse(
                    id, caseNo, salesOrderId, storeId, status, triggerReasons,
                    null, approvalRequestId, evaluationNo, validUntil,
                    submittedBy, submittedAt, decidedAt, true,
                    lines.stream().map(PriceApprovalLineDto::redacted).toList(),
                    events);
        }
    }

    public record DecidePriceApprovalCaseRequest(
            @Min(1) int stepOrder,
            boolean approve,
            @Size(max = 300) String comment) { }

    public record OverridePriceApprovalCaseRequest(
            @NotBlank @Size(max = 300) String reason) { }
}
