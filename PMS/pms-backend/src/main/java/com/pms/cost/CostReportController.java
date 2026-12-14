package com.pms.cost;

import com.pms.platform.web.CsvExport;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/reports")
class CostReportController {

    private final ProductionCostService service;

    CostReportController(ProductionCostService service) {
        this.service = service;
    }

    @GetMapping("/cost-variance.csv")
    @PreAuthorize("hasAuthority('REPORT_EXPORT') and hasAuthority('COST_ANALYZE')")
    ResponseEntity<byte[]> costVarianceCsv(
            @RequestParam(required = false) UUID factoryId,
            @RequestParam(required = false) UUID woId) {
        VarianceReportResponse report = service.variances(factoryId, woId);
        List<String> headers = List.of(
                "Production Cost ID", "Variance Type", "Cost Element",
                "Standard Amount", "Actual Amount", "Variance Amount", "Favourable");
        List<List<Object>> rows = report.rows().stream()
                .map(r -> List.<Object>of(
                        r.productionCostId(),
                        r.varianceType().name(),
                        r.costElement().name(),
                        r.standardAmount(),
                        r.actualAmount(),
                        r.varianceAmount(),
                        r.favourable()))
                .toList();
        return CsvExport.response("cost-variance-report.csv", headers, rows);
    }
}
