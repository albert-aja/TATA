package com.pms.inventory;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

record ReplenishmentSignalResponse(UUID id, UUID factoryId, UUID itemId, String itemCode, String itemName,
                                   String baseUom, BigDecimal onHandQty, BigDecimal reservedQty,
                                   BigDecimal availableQty, BigDecimal reorderPoint, BigDecimal safetyStock,
                                   BigDecimal suggestedQty, String status, UUID acknowledgedBy,
                                   Instant acknowledgedAt, Instant resolvedAt, Instant updatedAt) { }

record ReplenishmentPage(List<ReplenishmentSignalResponse> items, long totalCount) { }
