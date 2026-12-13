package com.pms.cost;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

// ------------------------------------------------------------ Cost Ledger
record CostLedgerRequest(
        @NotNull UUID factoryId,
        @NotNull UUID itemId,
        UUID lotId,
        UUID woId,
        @NotNull BigDecimal qty,
        @NotNull @DecimalMin("0") BigDecimal unitCost,
        String currency,
        @NotBlank String costElement,
        @NotBlank String inventoryState,
        UUID costRateId,
        UUID overheadAllocationRuleId,
        @Size(max = 300) String note) { }

record CostLedgerResponse(
        UUID id, Instant occurredAt, UUID factoryId, UUID legalEntityId, UUID itemId,
        UUID lotId, UUID movementLedgerId, UUID woId, String sourceRef, BigDecimal qty,
        BigDecimal unitCost, BigDecimal amount, String currency, ActualCostElement costElement,
        InventoryCostState inventoryState, UUID costRateId, UUID overheadAllocationRuleId,
        String note, UUID createdBy) { }

// ------------------------------------------------------------ Production Cost
record ProductionCostComputeRequest(
        @NotNull UUID woId,
        Map<UUID, @DecimalMin("0") BigDecimal> materialUnitPrices) { }

record WaiveCompletenessRequest(
        @NotBlank String component,
        @NotBlank @Size(max = 500) String reason) { }

record ProductionCostElementResponse(
        UUID id, ActualCostElement costElement, BigDecimal amountTotal, BigDecimal amountPerBaseUom,
        UUID costRateId, UUID overheadAllocationRuleId) { }

record ProductionCostUnitResponse(UUID id, String serialNo, BigDecimal unitCost) { }

record ProductionCostCompletenessResponse(
        UUID id, CompletenessComponent component, CompletenessState state,
        UUID waivedBy, String waiveReason, Instant checkedAt) { }

record ProductionVarianceResponse(
        UUID id, UUID productionCostId, UUID standardRevisionId, ActualCostElement costElement,
        VarianceType varianceType, BigDecimal standardAmount, BigDecimal actualAmount,
        BigDecimal varianceAmount, boolean favourable) { }

record ProductionCostSummaryResponse(
        UUID id, UUID woId, String woNo, UUID factoryId, UUID legalEntityId, UUID itemId,
        String itemCode, String itemName, UUID lotId, String lotNo, ProductionCostScope scope,
        BigDecimal qtyGood, String baseUom, String currency, UUID standardRevisionId,
        int costVersion, ProductionCostStatus status, UUID supersedesId, UUID adjustmentId,
        BigDecimal totalAmount, BigDecimal costPerBaseUom, Instant finalizedAt, Instant publishedAt) { }

record ProductionCostDetailResponse(
        UUID id, UUID woId, String woNo, UUID factoryId, UUID legalEntityId, UUID itemId,
        String itemCode, String itemName, UUID lotId, String lotNo, ProductionCostScope scope,
        BigDecimal qtyGood, String baseUom, String currency, String reportingCurrency,
        BigDecimal reportingAmount, String fxRateRef, UUID standardRevisionId, int costVersion,
        ProductionCostStatus status, UUID supersedesId, UUID adjustmentId, BigDecimal totalAmount,
        BigDecimal costPerBaseUom, String contentHash, Instant manufacturedAt,
        Instant finalizedAt, UUID finalizedBy, Instant publishedAt,
        java.util.List<ProductionCostElementResponse> elements,
        java.util.List<ProductionCostUnitResponse> units,
        java.util.List<ProductionCostCompletenessResponse> completeness,
        java.util.List<ProductionVarianceResponse> variances) { }

// ------------------------------------------------------------ Adjustments & Variance
record CostAdjustmentCreateRequest(
        @NotBlank @Size(max = 40) String reasonCode,
        @NotBlank @Size(max = 500) String reasonText,
        @NotEmpty Map<String, BigDecimal> elementDeltas) { }

record CostAdjustmentResponse(
        UUID id, UUID productionCostId, UUID factoryId, CostAdjustmentStatus status,
        String reasonCode, String reasonText, Map<String, BigDecimal> elementDeltas,
        UUID preparedBy, Instant submittedAt, UUID approvedBy, Instant approvedAt,
        String rejectionReason, UUID resultingProductionCostId, Integer resultingCostVersion) { }

record VarianceReportResponse(
        BigDecimal totalStandardAmount, BigDecimal totalActualAmount, BigDecimal totalVarianceAmount,
        java.util.List<ProductionVarianceResponse> rows) { }
