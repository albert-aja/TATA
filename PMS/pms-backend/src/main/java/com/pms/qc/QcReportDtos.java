package com.pms.qc;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** DTOs for quality trends, inspection pass rates, and top defect codes. */
record InspectionTypeBreakdown(
        String inspectionType,
        int total,
        int passed,
        int failed,
        int conditional,
        int open,
        BigDecimal passRatePct) { }

record TopDefectRow(
        UUID defectCodeId,
        String code,
        String name,
        String category,
        int occurrences,
        BigDecimal totalQty) { }

record QcReportResponse(
        UUID factoryId,
        LocalDate from,
        LocalDate to,
        int totalInspections,
        int passedInspections,
        int failedInspections,
        int conditionalInspections,
        int openInspections,
        BigDecimal overallPassRatePct,
        int openNcrCount,
        int openRecallCount,
        List<InspectionTypeBreakdown> byType,
        List<TopDefectRow> topDefects) { }
