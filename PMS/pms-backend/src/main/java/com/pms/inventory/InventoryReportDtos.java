package com.pms.inventory;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** DTOs for operational inventory and dispatch reports. Zero financial or valuation columns per A5. */
record InventorySummaryRow(
        UUID factoryId,
        UUID itemId,
        String itemCode,
        String itemName,
        String baseUom,
        String inventoryClass,
        BigDecimal onHandBase,
        BigDecimal reservedBase,
        BigDecimal availableBase,
        BigDecimal quarantinedBase,
        BigDecimal expiredBase,
        int lotCount) { }

record InventoryReportResponse(
        UUID factoryId,
        BigDecimal totalOnHandBase,
        BigDecimal totalReservedBase,
        BigDecimal totalAvailableBase,
        BigDecimal totalQuarantinedBase,
        BigDecimal totalExpiredBase,
        List<InventorySummaryRow> rows) { }

record DispatchBreakdownRow(
        String transferType,
        String status,
        int shipmentCount,
        BigDecimal dispatchedQtyBase,
        BigDecimal receivedQtyBase) { }

record DispatchReportResponse(
        UUID factoryId,
        LocalDate from,
        LocalDate to,
        int totalShipments,
        int dispatchedShipments,
        int closedShipments,
        int totalPallets,
        BigDecimal totalDispatchedQtyBase,
        BigDecimal totalReceivedQtyBase,
        List<DispatchBreakdownRow> breakdown) { }
