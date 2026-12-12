package com.pms.inventory;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * One stock movement. The (sourceDocType, sourceDocId, sourceLineId, kind) combination is the idempotency key:
 * posting it again changes nothing.
 */
public record PostingCommand(UUID factoryId, UUID warehouseId, UUID binId, UUID itemId, InventoryClass inventoryClass,
                             MovementKind kind, BigDecimal qty, String uom, LotSpec lot, List<String> serials,
                             String sourceDocType, UUID sourceDocId, String sourceLineId, UUID commandId, UUID correlationId,
                             String expiredOverrideReason) {

    public PostingCommand(UUID factoryId, UUID warehouseId, UUID binId, UUID itemId, InventoryClass inventoryClass,
                          MovementKind kind, BigDecimal qty, String uom, LotSpec lot, List<String> serials,
                          String sourceDocType, UUID sourceDocId, String sourceLineId, UUID commandId, UUID correlationId) {
        this(factoryId, warehouseId, binId, itemId, inventoryClass, kind, qty, uom, lot, serials,
                sourceDocType, sourceDocId, sourceLineId, commandId, correlationId, null);
    }
}
