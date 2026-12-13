package com.pms.cost;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/cost")
class ProductionCostController {

    private final ProductionCostService service;

    ProductionCostController(ProductionCostService service) {
        this.service = service;
    }

    @GetMapping("/ledger")
    @PreAuthorize("hasAuthority('COST_VIEW')")
    List<CostLedgerResponse> listLedger(@RequestParam(required = false) UUID factoryId,
                                        @RequestParam(required = false) UUID woId) {
        return service.listLedger(factoryId, woId);
    }

    @PostMapping("/ledger")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyAuthority('COST_STD_PREPARE','COST_ACTUAL_FINALIZE')")
    CostLedgerResponse postLedger(@Valid @RequestBody CostLedgerRequest req) {
        return service.postManualLedger(req);
    }

    @GetMapping("/production")
    @PreAuthorize("hasAuthority('COST_VIEW')")
    List<ProductionCostSummaryResponse> listProduction(@RequestParam(required = false) UUID factoryId,
                                                       @RequestParam(required = false) UUID woId,
                                                       @RequestParam(required = false) String status) {
        return service.listProductionCosts(factoryId, woId, status);
    }

    @GetMapping("/production/{id}")
    @PreAuthorize("hasAuthority('COST_VIEW')")
    ProductionCostDetailResponse getProduction(@PathVariable UUID id) {
        return service.getProductionCost(id);
    }

    @PostMapping("/production/compute")
    @PreAuthorize("hasAnyAuthority('COST_STD_PREPARE','COST_ACTUAL_FINALIZE')")
    ProductionCostDetailResponse compute(@Valid @RequestBody ProductionCostComputeRequest req) {
        return service.computeProvisional(req);
    }

    @PostMapping("/production/{id}/waive")
    @PreAuthorize("hasAuthority('COST_OVERRIDE')")
    ProductionCostDetailResponse waive(@PathVariable UUID id, @Valid @RequestBody WaiveCompletenessRequest req) {
        return service.waiveCompleteness(id, req);
    }

    @PostMapping("/production/{id}/finalize")
    @PreAuthorize("hasAuthority('COST_ACTUAL_FINALIZE')")
    ProductionCostDetailResponse finalizeCost(@PathVariable UUID id) {
        return service.finalizeCost(id);
    }

    @GetMapping("/adjustments")
    @PreAuthorize("hasAuthority('COST_VIEW')")
    List<CostAdjustmentResponse> listAdjustments(@RequestParam(required = false) UUID factoryId,
                                                 @RequestParam(required = false) UUID productionCostId) {
        return service.listAdjustments(factoryId, productionCostId);
    }

    @PostMapping("/production/{id}/adjustments")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('COST_ADJUST')")
    CostAdjustmentResponse createAdjustment(@PathVariable UUID id, @Valid @RequestBody CostAdjustmentCreateRequest req) {
        return service.createAdjustment(id, req);
    }

    @PostMapping("/adjustments/{adjId}/submit")
    @PreAuthorize("hasAuthority('COST_ADJUST')")
    CostAdjustmentResponse submitAdjustment(@PathVariable UUID adjId) {
        return service.submitAdjustment(adjId);
    }

    @PostMapping("/adjustments/{adjId}/approve")
    @PreAuthorize("hasAuthority('COST_ADJUST_APPROVE')")
    CostAdjustmentResponse approveAdjustment(@PathVariable UUID adjId) {
        return service.approveAdjustment(adjId);
    }

    @PostMapping("/adjustments/{adjId}/reject")
    @PreAuthorize("hasAuthority('COST_ADJUST_APPROVE')")
    CostAdjustmentResponse rejectAdjustment(@PathVariable UUID adjId, @Valid @RequestBody RejectRequest req) {
        return service.rejectAdjustment(adjId, req);
    }

    @GetMapping("/variances")
    @PreAuthorize("hasAuthority('COST_ANALYZE')")
    VarianceReportResponse variances(@RequestParam(required = false) UUID factoryId,
                                     @RequestParam(required = false) UUID woId) {
        return service.variances(factoryId, woId);
    }
}
