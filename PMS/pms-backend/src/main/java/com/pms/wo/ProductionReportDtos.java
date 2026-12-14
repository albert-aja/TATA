package com.pms.wo;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** DTOs for production WIP/yield/on-time WO and OEE-lite operational reports. */
record ItemYieldRow(
        UUID itemId,
        String itemCode,
        String itemName,
        BigDecimal outputQtyBase,
        BigDecimal scrapQtyBase,
        BigDecimal yieldPct) { }

record ProductionReportResponse(
        UUID factoryId,
        LocalDate from,
        LocalDate to,
        int activeWorkOrders,
        BigDecimal openWipQtyBase,
        BigDecimal totalOutputQtyBase,
        BigDecimal totalScrapQtyBase,
        BigDecimal overallYieldPct,
        int completedOnTimeCount,
        int completedLateCount,
        int completedUnscheduledCount,
        BigDecimal onTimePct,
        List<ItemYieldRow> itemYields) { }

record WorkstationOeeRow(
        UUID workstationId,
        String workstationCode,
        String workstationName,
        String workstationType,
        int plannedShiftMinutes,
        int unplannedDowntimeMinutes,
        int plannedDowntimeMinutes,
        BigDecimal goodQtyBase,
        BigDecimal defectQtyBase,
        String dataStatus,
        String insufficientReason,
        BigDecimal availabilityPct,
        BigDecimal performancePct,
        BigDecimal qualityPct,
        BigDecimal oeePct) { }

record OeeReportResponse(
        UUID factoryId,
        LocalDate from,
        LocalDate to,
        int computedWorkstations,
        int insufficientDataWorkstations,
        List<WorkstationOeeRow> workstations) { }
