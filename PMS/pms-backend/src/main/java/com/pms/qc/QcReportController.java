package com.pms.qc;

import java.time.LocalDate;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/reports")
class QcReportController {

    private final QcReportService service;

    QcReportController(QcReportService service) {
        this.service = service;
    }

    @GetMapping("/quality")
    @PreAuthorize("hasAuthority('REPORT_VIEW') and hasAuthority('QC_VIEW')")
    QcReportResponse quality(
            @RequestParam(required = false) UUID factoryId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return service.qualityReport(factoryId, from, to);
    }

    @GetMapping("/quality.csv")
    @PreAuthorize("hasAuthority('REPORT_EXPORT') and hasAuthority('QC_VIEW')")
    ResponseEntity<byte[]> qualityCsv(
            @RequestParam(required = false) UUID factoryId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return service.qualityCsv(factoryId, from, to);
    }
}
