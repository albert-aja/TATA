package com.pms.wo;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** One line of an issue/return/consume/scrap request. {@code qty} is in the requirement's unit (the component's base unit). */
record ExecLineRequest(@NotNull Integer lineNo, @NotNull BigDecimal qty, UUID binId, UUID lotId, List<@Size(max = 100) String> serials, @Size(max = 40) String reasonCode) { }

record IssueRequest(@NotNull UUID warehouseId, @NotEmpty @Valid List<ExecLineRequest> lines) { }

record UseRequest(@NotEmpty @Valid List<ExecLineRequest> lines) { }

record OutputRequest(UUID warehouseId, UUID binId, @NotNull BigDecimal qty, @Size(max = 10) String uom, @Size(max = 60) String lotNo,
                     Instant manufacturedAt, Instant expiresAt, List<@Size(max = 100) String> serials) { }

record MovementResponse(UUID id, String kind, String docNo, Integer lineNo, UUID itemId, String itemCode, UUID lotId, String lotNo, BigDecimal qty, String uom,
                        UUID warehouseId, UUID binId, UUID ledgerId, String reasonCode, List<String> serials, UUID recordedBy, Instant recordedAt) { }

record ExecutionResponse(boolean duplicate, WorkOrderResponse workOrder, List<MovementResponse> movements) { }

record GenealogyInput(UUID componentItemId, String componentCode, UUID lotId, String lotNo, BigDecimal issuedQty, BigDecimal returnedQty, BigDecimal consumedQty, BigDecimal scrappedQty) { }

record GenealogyOutput(UUID itemId, String itemCode, UUID lotId, String lotNo, BigDecimal qty) { }

record GenealogyResponse(UUID workOrderId, String workOrderNo, List<GenealogyInput> inputs, List<GenealogyOutput> outputs) { }

record TraceEntry(UUID workOrderId, String workOrderNo, UUID factoryId, String role, BigDecimal qty, List<GenealogyOutput> outputs, List<GenealogyInput> inputs) { }
