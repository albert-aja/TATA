package com.pms.cost;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

// ------------------------------------------------------------ Shared
record RejectRequest(@NotBlank @Size(max = 500) String reason) { }

record LifecycleHistoryResponse(UUID id, CostLifecycleEntityType entityType, UUID entityId,
                                CostLifecycleStatus fromStatus, CostLifecycleStatus toStatus,
                                UUID actor, Instant at, String reason) { }

// ------------------------------------------------------------ Rates
record CostRateRequest(
        @NotNull UUID factoryId,
        @NotBlank String rateType,
        UUID workstationId,
        @NotNull @DecimalMin("0") BigDecimal ratePerHour,
        String currency,
        @NotNull LocalDate effectiveFrom) { }

record CostRateUpdateRequest(
        @NotNull @DecimalMin("0") BigDecimal ratePerHour,
        String currency,
        @NotNull LocalDate effectiveFrom) { }

record CostRateResponse(
        UUID id, UUID factoryId, UUID legalEntityId, CostRateType rateType, UUID workstationId,
        String workstationCode, BigDecimal ratePerHour, String currency, LocalDate effectiveFrom,
        CostLifecycleStatus status, String contentHash, UUID preparedBy, Instant submittedAt,
        UUID approvedBy, Instant approvedAt, String rejectionReason, long version) { }

// ------------------------------------------------------------ Overhead
record OverheadPoolRequest(
        @NotNull UUID factoryId,
        @NotBlank @Size(max = 40) @Pattern(regexp = "[A-Za-z0-9][A-Za-z0-9._-]*") String code,
        @NotBlank @Size(max = 150) String name) { }

record OverheadPoolActiveRequest(boolean active) { }

record OverheadPoolResponse(
        UUID id, UUID factoryId, UUID legalEntityId, String code, String name, boolean active, long version) { }

record OverheadRuleRequest(
        @NotBlank String allocationBasis,
        @NotNull @DecimalMin("0") BigDecimal ratePerBasisUnit,
        String currency,
        @NotNull LocalDate effectiveFrom) { }

record OverheadRuleResponse(
        UUID id, UUID poolId, UUID factoryId, String poolCode, String poolName, int ruleNo,
        OverheadAllocationBasis allocationBasis, BigDecimal ratePerBasisUnit, String currency,
        LocalDate effectiveFrom, CostLifecycleStatus status, String contentHash, UUID preparedBy,
        Instant submittedAt, UUID approvedBy, Instant approvedAt, String rejectionReason, long version) { }

// ------------------------------------------------------------ Standard Costing
record StandardCostElementRequest(
        @NotBlank String costElement,
        UUID componentItemId,
        @Size(max = 120) String rtgOperationRef,
        UUID costRateId,
        UUID overheadAllocationRuleId,
        @NotNull @DecimalMin("0") BigDecimal qtyPerBase,
        @NotNull @DecimalMin("0") BigDecimal unitPriceOrRate,
        @NotBlank String priceSource) { }

record StandardCostRevisionRequest(
        @NotNull UUID factoryId,
        @NotNull UUID itemId,
        @NotNull LocalDate effectiveFrom,
        String kind,
        String costingBasis,
        UUID correctsRevisionId,
        @Size(max = 500) String reason,
        @DecimalMin("0.0001") BigDecimal lotSizeBasis,
        String currency,
        @NotEmpty @Valid List<StandardCostElementRequest> elements) { }

record ComponentPriceOverrideRequest(
        @NotNull @DecimalMin("0") BigDecimal unitPrice,
        String priceSource) { }

record StandardCostRollupRequest(
        @NotNull UUID factoryId,
        @NotNull UUID itemId,
        @NotNull LocalDate effectiveFrom,
        String costingBasis,
        @NotNull @Positive BigDecimal lotSizeBasis,
        String currency,
        Map<UUID, @Valid ComponentPriceOverrideRequest> componentPrices,
        @Size(max = 500) String reason) { }

record StandardCostUpdateRequest(
        @NotNull LocalDate effectiveFrom,
        String costingBasis,
        @DecimalMin("0.0001") BigDecimal lotSizeBasis,
        @Size(max = 500) String reason,
        @NotEmpty @Valid List<StandardCostElementRequest> elements) { }

record StandardCostElementResponse(
        UUID id, int lineNo, CostElementType costElement, UUID componentItemId, String componentItemCode,
        String componentItemName, String rtgOperationRef, UUID costRateId, UUID overheadAllocationRuleId,
        BigDecimal qtyPerBase, BigDecimal unitPriceOrRate, CostPriceSource priceSource, BigDecimal amountPerBaseUom) { }

record StandardCostSummaryResponse(
        UUID revisionId, UUID seriesId, UUID factoryId, UUID legalEntityId, UUID itemId, String itemCode,
        String itemName, String baseUom, String currency, int revisionNo, CostLifecycleStatus status,
        StandardRevisionKind kind, CostingBasis costingBasis, UUID correctsRevisionId, String reason,
        LocalDate effectiveFrom, BigDecimal lotSizeBasis, BigDecimal totalPerBaseUom, String contentHash,
        UUID preparedBy, Instant submittedAt, UUID approvedBy, Instant approvedAt, Instant publishedAt,
        String rejectionReason, long version) { }

record StandardCostDetailResponse(
        UUID revisionId, UUID seriesId, UUID factoryId, UUID legalEntityId, UUID itemId, String itemCode,
        String itemName, String baseUom, String currency, int revisionNo, CostLifecycleStatus status,
        StandardRevisionKind kind, CostingBasis costingBasis, UUID correctsRevisionId, String reason,
        LocalDate effectiveFrom, UUID bomVersionId, UUID routingVersionId, BigDecimal lotSizeBasis,
        BigDecimal totalPerBaseUom, String reportingCurrency, BigDecimal reportingAmount, String fxRateRef,
        String contentHash, UUID preparedBy, Instant submittedAt, UUID approvedBy, Instant approvedAt,
        Instant publishedAt, String rejectionReason, long version,
        List<StandardCostElementResponse> elements,
        List<LifecycleHistoryResponse> history) { }
