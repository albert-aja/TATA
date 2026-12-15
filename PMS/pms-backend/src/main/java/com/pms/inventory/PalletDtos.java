package com.pms.inventory;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

record PalletRequest(@NotNull UUID warehouseId, UUID binId) { }

record PalletContentRequest(@NotNull UUID itemId, @Size(max = 60) String lotNo, UUID lotId, String inventoryClass,
                            @NotNull @Digits(integer = 14, fraction = 4) BigDecimal qty, @Size(max = 5000) List<@Size(max = 100) String> serials) { }

record PalletContentsRequest(@Valid @Size(max = 200) List<PalletContentRequest> lines) { }

record PalletContentResponse(UUID itemId, String itemCode, String itemName, UUID lotId, String lotNo, String inventoryClass, BigDecimal qty, String uom, List<String> serials) { }

record PalletResponse(UUID id, String code, UUID factoryId, UUID warehouseId, UUID binId, String status, Instant labelPrintedAt, UUID createdBy, long version,
                      List<PalletContentResponse> contents, boolean consistent, boolean duplicate) {
    PalletResponse asDuplicate() {
        return new PalletResponse(id, code, factoryId, warehouseId, binId, status, labelPrintedAt, createdBy, version, contents, consistent, true);
    }
}

record PalletSummary(UUID id, String code, UUID factoryId, UUID warehouseId, UUID binId, String status, int contentCount, Instant createdAt) { }

record LabelRequest(@Min(1) @Max(20) Integer copies, @Pattern(regexp = "INTERNAL|SSCC", message = "supported formats are INTERNAL and SSCC") String format) { }

record LabelLine(String itemCode, String itemName, String lotNo, BigDecimal qty, String uom) { }

/** What a printer (or the mobile app) needs for one pallet label; no printer I/O happens on the server. */
record LabelResponse(String code, String barcodeText, String human, int copies, String format, Instant printedAt, List<LabelLine> lines, boolean duplicate) {
    LabelResponse asDuplicate() { return new LabelResponse(code, barcodeText, human, copies, format, printedAt, lines, true); }
}
