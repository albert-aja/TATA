package com.pms.inventory;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

record CreateStockCountLineInput(
        @NotNull UUID itemId,
        UUID binId,
        UUID lotId,
        @NotNull InventoryClass inventoryClass) { }

record CreateStockCountRequest(
        @NotNull UUID warehouseId,
        UUID binId,
        @Size(max = 15) String countType,
        @Size(max = 300) String reason,
        @Valid List<CreateStockCountLineInput> lines) { }

record RecordCountLineInput(
        Integer lineNo,
        @NotNull UUID itemId,
        UUID binId,
        UUID lotId,
        @NotNull InventoryClass inventoryClass,
        @NotNull @DecimalMin("0") BigDecimal countedQty,
        List<@Size(max = 100) String> serialsCounted,
        @Size(max = 300) String note) { }

record RecordCountLinesRequest(
        @NotEmpty @Valid List<RecordCountLineInput> lines) { }

record StockCountLineResponse(
        int lineNo,
        UUID itemId,
        String itemCode,
        UUID binId,
        UUID lotId,
        String lotNo,
        String inventoryClass,
        BigDecimal systemQty,
        BigDecimal countedQty,
        BigDecimal varianceQty,
        String uom,
        List<String> serialsCounted,
        String note) { }

record StockCountSummary(
        UUID id,
        String no,
        UUID factoryId,
        UUID warehouseId,
        UUID binId,
        String countType,
        String status,
        String reason,
        UUID submittedBy,
        UUID approvedBy,
        Instant createdAt,
        int lineCount) { }

record StockCountResponse(
        UUID id,
        String no,
        UUID factoryId,
        UUID warehouseId,
        UUID binId,
        String countType,
        String status,
        String reason,
        UUID submittedBy,
        UUID approvedBy,
        Instant decidedAt,
        String decisionNote,
        Instant createdAt,
        long version,
        List<StockCountLineResponse> lines,
        boolean duplicate) {

    StockCountResponse asDuplicate() {
        return new StockCountResponse(id, no, factoryId, warehouseId, binId, countType, status, reason,
                submittedBy, approvedBy, decidedAt, decisionNote, createdAt, version, lines, true);
    }
}

record CountDecisionRequest(@Size(max = 300) String note) { }

record CountRejectRequest(@Size(max = 300) String note) { }
