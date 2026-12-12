package com.pms.procurement;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

record PoLineRequest(@NotNull UUID itemId, @NotNull @Digits(integer = 14, fraction = 4) BigDecimal qty, @NotBlank @Size(max = 10) String uom) { }

record PoRequest(@NotNull UUID factoryId, @NotNull UUID supplierId, LocalDate expectedDate, @Size(min = 3, max = 3) String currency,
                 @Size(max = 300) String note, @NotEmpty @Valid List<PoLineRequest> lines) { }

record PoLineResponse(UUID id, int lineNo, UUID itemId, String itemCode, String itemName, BigDecimal qty, String uom, BigDecimal receivedQty) { }

record PoResponse(UUID id, String no, UUID factoryId, UUID supplierId, String supplierCode, String status, String currency, LocalDate expectedDate,
                  String note, UUID createdBy, UUID submittedBy, UUID approvedBy, Instant decidedAt, String decisionNote, long version,
                  List<PoLineResponse> lines, boolean duplicate) {
    PoResponse asDuplicate() {
        return new PoResponse(id, no, factoryId, supplierId, supplierCode, status, currency, expectedDate, note, createdBy, submittedBy, approvedBy, decidedAt, decisionNote, version, lines, true);
    }
}

record PoSummary(UUID id, String no, UUID factoryId, UUID supplierId, String supplierCode, String status, LocalDate expectedDate, int lineCount, Instant createdAt) { }

record PoDecisionRequest(@Size(max = 300) String note) { }

record PoRejectRequest(@NotBlank @Size(max = 300) String note) { }
