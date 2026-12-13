package com.pms.procurement;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

final class SupplierReturnDtos {

    private SupplierReturnDtos() { }

    record SupplierReturnPage<T>(List<T> items, long totalCount) { }

    record SupplierReturnLineRequest(
            UUID receiptLineId,
            @NotNull UUID itemId,
            UUID binId,
            UUID lotId,
            @Size(max = 60) String lotNo,
            @NotNull @DecimalMin("0.0001") @Digits(integer = 14, fraction = 4) BigDecimal qty,
            @NotBlank @Size(max = 10) String uom,
            @Size(max = 15) String inventoryClass,
            @Size(max = 15) String disposition,
            List<@Size(max = 100) String> serials) { }

    record SupplierReturnRequest(
            @NotNull UUID warehouseId,
            @NotNull UUID supplierId,
            UUID goodsReceiptId,
            UUID poId,
            UUID ncrId,
            @NotBlank @Size(max = 40) String reasonCode,
            @Size(max = 500) String note,
            @NotEmpty @Valid List<SupplierReturnLineRequest> lines) { }

    record SupplierReturnDecisionRequest(@Size(max = 500) String note) { }

    record SupplierReturnReasonRequest(@NotBlank @Size(max = 500) String reason) { }

    record SupplierReturnLineResponse(
            UUID id,
            int lineNo,
            UUID receiptLineId,
            UUID itemId,
            String itemCode,
            String itemName,
            UUID binId,
            UUID lotId,
            String lotNo,
            BigDecimal qty,
            String uom,
            String inventoryClass,
            String disposition,
            UUID ledgerId,
            List<String> serials) { }

    record SupplierReturnSummary(
            UUID id,
            String no,
            UUID factoryId,
            UUID warehouseId,
            UUID supplierId,
            String supplierCode,
            UUID ncrId,
            String status,
            String reasonCode,
            int lineCount,
            Instant createdAt) { }

    record SupplierReturnResponse(
            UUID id,
            String no,
            UUID factoryId,
            UUID warehouseId,
            UUID supplierId,
            String supplierCode,
            UUID goodsReceiptId,
            UUID poId,
            UUID ncrId,
            String status,
            String reasonCode,
            String note,
            UUID createdBy,
            UUID submittedBy,
            UUID approvedBy,
            Instant decidedAt,
            String decisionNote,
            UUID dispatchedBy,
            Instant dispatchedAt,
            UUID closedBy,
            Instant closedAt,
            Instant createdAt,
            boolean duplicate,
            List<SupplierReturnLineResponse> lines) {
        SupplierReturnResponse asDuplicate() {
            return new SupplierReturnResponse(id, no, factoryId, warehouseId, supplierId, supplierCode,
                    goodsReceiptId, poId, ncrId, status, reasonCode, note, createdBy, submittedBy,
                    approvedBy, decidedAt, decisionNote, dispatchedBy, dispatchedAt, closedBy, closedAt,
                    createdAt, true, lines);
        }
    }
}
