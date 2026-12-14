package com.pms.wo;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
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

/** DTOs for production planning, material readiness, and workstation schedule views. */
record PlanLineInput(
        @NotNull UUID itemId,
        @NotNull BigDecimal plannedQty,
        @NotBlank @Size(max = 10) String uom,
        @NotNull LocalDate dueDate,
        @Min(1) @Max(9) Integer priority,
        @Size(max = 12) String source,
        @Size(max = 100) String sourceRef,
        UUID outputWarehouseId,
        @Size(max = 300) String notes) { }

/** {@code version} is the optimistic-lock token and is required when updating a draft plan. */
record ProductionPlanRequest(
        @NotNull UUID factoryId,
        @NotBlank @Size(max = 150) String name,
        @NotNull LocalDate periodFrom,
        @NotNull LocalDate periodTo,
        @Size(max = 500) String notes,
        @NotEmpty @Valid List<PlanLineInput> lines,
        Long version) { }

record GenerateWorkOrdersRequest(List<UUID> lineIds, LocalDate defaultPlannedStart) { }

record RescheduleWorkOrderRequest(
        LocalDate plannedStart,
        LocalDate plannedEnd,
        @Min(1) @Max(9) Integer priority,
        @NotNull Long version) { }

record PlanCancelRequest(@NotBlank @Size(max = 300) String reason) { }

record PlanLineWorkOrderRef(
        UUID id,
        String no,
        String status,
        BigDecimal plannedQty,
        BigDecimal plannedBaseQty,
        String uom,
        LocalDate plannedStart,
        LocalDate plannedEnd,
        int priority) { }

record PlanLineResponse(
        UUID id,
        int lineNo,
        UUID itemId,
        String itemCode,
        String itemName,
        String baseUom,
        BigDecimal plannedQty,
        String uom,
        BigDecimal plannedBaseQty,
        LocalDate dueDate,
        int priority,
        String source,
        String sourceRef,
        UUID outputWarehouseId,
        String notes,
        BigDecimal fgAvailableBaseQty,
        BigDecimal convertedBaseQty,
        BigDecimal remainingBaseQty,
        List<PlanLineWorkOrderRef> workOrders) { }

record ComponentReadinessRow(
        UUID componentItemId,
        String componentCode,
        String componentName,
        String baseUom,
        BigDecimal grossRequiredBaseQty,
        BigDecimal onHandBaseQty,
        BigDecimal reservedBaseQty,
        BigDecimal availableBaseQty,
        BigDecimal shortageBaseQty) { }

record PlanReadinessResponse(
        UUID planId,
        String planNo,
        String status,
        boolean ready,
        List<String> missingBomItemCodes,
        List<ComponentReadinessRow> components) { }

record ProductionPlanSummary(
        UUID id,
        String no,
        UUID factoryId,
        String name,
        LocalDate periodFrom,
        LocalDate periodTo,
        String status,
        int lineCount,
        Instant createdAt) { }

record ProductionPlanResponse(
        UUID id,
        String no,
        UUID factoryId,
        String name,
        LocalDate periodFrom,
        LocalDate periodTo,
        String status,
        String notes,
        UUID confirmedBy,
        Instant confirmedAt,
        UUID closedBy,
        Instant closedAt,
        String statusReason,
        UUID createdBy,
        Instant createdAt,
        long version,
        List<PlanLineResponse> lines) { }

record GenerateWorkOrdersResponse(ProductionPlanResponse plan, List<WorkOrderSummary> createdWorkOrders) { }

record ScheduledOperationItem(
        int seq,
        String name,
        String workstationType,
        UUID workstationId,
        String workstationCode,
        String status,
        BigDecimal plannedMinutes) { }

record ScheduledWorkOrderItem(
        UUID id,
        String no,
        UUID itemId,
        String itemCode,
        String itemName,
        BigDecimal plannedQty,
        String uom,
        String status,
        LocalDate plannedStart,
        LocalDate plannedEnd,
        int priority,
        long version,
        BigDecimal totalPlannedMinutes,
        List<ScheduledOperationItem> operations) { }

record WorkstationLoadSummary(
        UUID workstationId,
        String workstationCode,
        String workstationName,
        String workstationType,
        int operationCount,
        BigDecimal scheduledMinutes,
        int availableShiftMinutes,
        BigDecimal utilizationPct,
        boolean overloaded) { }

record ScheduleViewResponse(
        UUID factoryId,
        LocalDate from,
        LocalDate to,
        List<WorkstationLoadSummary> workstationLoads,
        List<ScheduledWorkOrderItem> workOrders) { }
