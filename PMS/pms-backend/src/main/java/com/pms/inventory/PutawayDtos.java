package com.pms.inventory;

import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.UUID;

record PutawayRequest(@NotNull UUID palletId, @NotNull UUID toBinId) { }

record PutawayResponse(UUID id, String no, UUID factoryId, UUID warehouseId, UUID palletId, String palletCode, UUID fromBinId, UUID toBinId, String status,
                       UUID createdBy, UUID doneBy, Instant doneAt, long version, boolean duplicate) {
    PutawayResponse asDuplicate() {
        return new PutawayResponse(id, no, factoryId, warehouseId, palletId, palletCode, fromBinId, toBinId, status, createdBy, doneBy, doneAt, version, true);
    }
}

record PutawaySummary(UUID id, String no, UUID warehouseId, UUID palletId, String palletCode, UUID fromBinId, UUID toBinId, String status, Instant createdAt) { }
