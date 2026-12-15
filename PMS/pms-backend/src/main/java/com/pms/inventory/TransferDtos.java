package com.pms.inventory;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

record TransferLineRequest(
        @NotNull UUID itemId,
        UUID fromBinId,
        UUID toBinId,
        UUID lotId,
        @Size(max = 60) String lotNo,
        @NotNull InventoryClass inventoryClass,
        @NotNull @DecimalMin("0.0001") BigDecimal qty,
        @NotBlank @Size(max = 10) String uom,
        List<@Size(max = 100) String> serials) { }

record TransferRequest(
        @NotNull UUID fromWarehouseId,
        @NotNull UUID toWarehouseId,
        @Size(max = 300) String reason,
        @NotEmpty @Valid List<TransferLineRequest> lines) { }

record TransferLineResponse(
        int lineNo,
        UUID itemId,
        String itemCode,
        UUID fromBinId,
        UUID toBinId,
        UUID lotId,
        String lotNo,
        String inventoryClass,
        BigDecimal qty,
        String uom,
        List<String> serials) { }

record TransferSummary(
        UUID id,
        String no,
        UUID factoryId,
        UUID fromWarehouseId,
        UUID toWarehouseId,
        String status,
        String reason,
        UUID postedBy,
        Instant postedAt,
        Instant createdAt,
        int lineCount) { }

record TransferResponse(
        UUID id,
        String no,
        UUID factoryId,
        UUID fromWarehouseId,
        UUID toWarehouseId,
        String status,
        String reason,
        UUID postedBy,
        Instant postedAt,
        Instant createdAt,
        long version,
        List<TransferLineResponse> lines,
        boolean duplicate) {

    TransferResponse asDuplicate() {
        return new TransferResponse(id, no, factoryId, fromWarehouseId, toWarehouseId,
                status, reason, postedBy, postedAt, createdAt, version, lines, true);
    }
}
