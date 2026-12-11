package com.pms.inventory;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

record AdjustmentLineRequest(@NotNull UUID itemId, UUID binId, @Size(max = 60) String lotNo, UUID lotId, Instant manufacturedAt, Instant expiresAt,
                             @NotNull BigDecimal qtyDelta, @NotBlank @Size(max = 10) String uom, InventoryClass inventoryClass, List<@Size(max = 100) String> serials) { }

record AdjustmentRequest(@NotNull UUID warehouseId, @NotBlank @Size(max = 300) String reason,
                         @NotEmpty @Valid List<AdjustmentLineRequest> lines) { }

record AdjustmentLineResponse(int lineNo, UUID itemId, String itemCode, UUID binId, String lotNo, UUID lotId, Instant manufacturedAt,
                              Instant expiresAt, BigDecimal qtyDelta, String uom, String inventoryClass, List<String> serials) { }

record AdjustmentResponse(UUID id, String no, UUID factoryId, UUID warehouseId, String reason, String status, UUID createdBy, UUID submittedBy,
                          UUID approvedBy, Instant decidedAt, String decisionNote, long version, List<AdjustmentLineResponse> lines) { }

record AdjustmentSummary(UUID id, String no, UUID factoryId, UUID warehouseId, String reason, String status, UUID createdBy,
                         Instant createdAt, int lineCount) { }

record DecisionRequest(@Size(max = 300) String note) { }

record RejectRequest(@NotBlank @Size(max = 300) String note) { }
