package com.pms.wo;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** {@code version} is the optimistic-lock token and is required when editing a draft. */
record WorkOrderRequest(@NotNull UUID factoryId, @NotNull UUID itemId, @NotNull BigDecimal plannedQty, @NotBlank @Size(max = 10) String uom,
                        LocalDate plannedStart, LocalDate plannedEnd, @Min(1) @Max(9) Integer priority, UUID outputWarehouseId, Long version) { }

record ReasonRequest(@NotBlank @Size(max = 300) String reason) { }

record OptionalReasonRequest(@Size(max = 200) String reason) { }

record WoOperationResponse(int seq, String name, String workstationType, UUID workstationId, String workstationCode, String status, boolean qcRequired,
                           BigDecimal plannedMinutes) { }

record WoRequirementResponse(int lineNo, UUID componentItemId, String componentCode, String componentName, BigDecimal requiredQty, String uom,
                             String issueMethod, boolean optional, BigDecimal reservedQty, BigDecimal issuedQty, BigDecimal consumedQty,
                             BigDecimal returnedQty, BigDecimal scrappedQty) { }

record StatusHistoryEntry(String fromStatus, String toStatus, String reason, UUID changedBy, Instant changedAt) { }

record WorkOrderResponse(UUID id, String no, UUID factoryId, UUID itemId, String itemCode, String itemName, BigDecimal plannedQty, String uom,
                         BigDecimal plannedBaseQty, String status, LocalDate plannedStart, LocalDate plannedEnd, int priority, UUID outputWarehouseId,
                         UUID planLineId, UUID bomVersionId, UUID routingVersionId, UUID releasedBy, Instant releasedAt, String statusReason, UUID createdBy,
                         Instant createdAt, long version, BigDecimal completedBaseQty, Instant actualStart, Instant actualEnd, List<WoOperationResponse> operations, List<WoRequirementResponse> requirements,
                         List<StatusHistoryEntry> history) { }

record WorkOrderSummary(UUID id, String no, UUID factoryId, UUID itemId, String itemCode, String itemName, BigDecimal plannedQty, String uom,
                        String status, LocalDate plannedStart, int priority, Instant createdAt) { }

record ReserveLineRequest(@NotNull Integer lineNo, @NotNull BigDecimal qty, UUID binId, UUID lotId) { }

record ReserveRequest(UUID warehouseId, @Valid List<ReserveLineRequest> lines) { }

record ShortageEntry(int lineNo, UUID componentItemId, String componentCode, BigDecimal requestedQty, BigDecimal reservedQty, BigDecimal shortQty) { }

record ReservationActionResponse(WorkOrderResponse workOrder, List<com.pms.inventory.ReservationService.ReservationView> reservations,
                                 List<ShortageEntry> shortages) { }
