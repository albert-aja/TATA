package com.pms.inventory;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

record StockRow(UUID factoryId, UUID warehouseId, UUID binId, UUID itemId, String itemCode, String itemName, String baseUom,
                UUID lotId, String lotNo, Instant expiresAt, String inventoryClass, BigDecimal qtyOnHand,
                BigDecimal qtyReserved, BigDecimal qtyAvailable) { }

record LedgerRow(UUID id, Instant occurredAt, UUID warehouseId, UUID binId, UUID itemId, String itemCode, UUID lotId, String lotNo,
                 String inventoryClass, String movementKind, BigDecimal qtyDelta, String uom, BigDecimal qtyDeltaBase,
                 String sourceDocType, UUID sourceDocId, UUID reversesLedgerId, List<String> serials) { }

record LotRow(UUID id, UUID itemId, String itemCode, String lotNo, Instant manufacturedAt, Instant expiresAt, String status) { }

record SerialRow(UUID id, UUID itemId, String itemCode, String serialNo, String lotNo, String status, UUID factoryId, UUID warehouseId, UUID binId) { }

record Mismatch(UUID warehouseId, UUID binId, UUID itemId, UUID lotId, String inventoryClass, BigDecimal ledgerQty, BigDecimal balanceQty) { }
