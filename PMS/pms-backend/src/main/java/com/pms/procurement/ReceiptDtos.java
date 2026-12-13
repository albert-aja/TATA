package com.pms.procurement;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

record ReceiptLineRequest(UUID poLineId, @NotNull UUID itemId, UUID binId, @NotNull @Digits(integer = 14, fraction = 4) BigDecimal qty, @NotBlank @Size(max = 10) String uom,
                          @Size(max = 60) String lotNo, Instant manufacturedAt, Instant expiresAt, String inventoryClass, List<@Size(max = 100) String> serials) { }

record ReceiptRequest(@NotNull UUID warehouseId, UUID poId, UUID supplierId, @Size(max = 60) String deliveryNoteNo,
                      @NotEmpty @Valid List<ReceiptLineRequest> lines) { }

record ReceiptLineResponse(UUID id, int lineNo, UUID poLineId, UUID itemId, String itemCode, UUID binId, String lotNo, Instant manufacturedAt, Instant expiresAt,
                           BigDecimal qty, String uom, String inventoryClass, List<String> serials, UUID lotId, String qcStatus) { }

record ReceiptResponse(UUID id, String no, UUID factoryId, UUID warehouseId, UUID poId, String poNo, UUID supplierId, String supplierCode, String status,
                       String deliveryNoteNo, UUID createdBy, UUID postedBy, Instant postedAt, long version, List<ReceiptLineResponse> lines,
                       boolean duplicate) {
    ReceiptResponse asDuplicate() {
        return new ReceiptResponse(id, no, factoryId, warehouseId, poId, poNo, supplierId, supplierCode, status, deliveryNoteNo, createdBy, postedBy, postedAt, version, lines, true);
    }
}

record ReceiptSummary(UUID id, String no, UUID factoryId, UUID warehouseId, UUID poId, UUID supplierId, String supplierCode, String status, int lineCount, Instant createdAt) { }

/** An open purchase order as the receipt form needs it; open quantities are exact, in the item's base unit. */
record PoReceivingLine(UUID id, int lineNo, UUID itemId, String itemCode, String itemName, String uom, BigDecimal qty, BigDecimal openBase, String baseUom) { }

record PoReceiving(UUID id, String no, UUID factoryId, UUID supplierId, String supplierCode, String status, List<PoReceivingLine> lines) { }
