package com.pms.platform.events;

import java.math.BigDecimal;
import java.util.UUID;

/** Emitted when a factory's available stock for an item drops to or below its reorder point. */
public record LowStockDetectedEvent(UUID signalId, UUID factoryId, UUID itemId, String itemCode, String itemName,
                                    String baseUom, BigDecimal availableQty, BigDecimal reorderPoint, BigDecimal suggestedQty) { }
