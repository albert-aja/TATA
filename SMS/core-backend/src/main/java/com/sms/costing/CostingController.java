package com.sms.costing;

import com.sms.common.security.SmsUserPrincipal;
import com.sms.costing.CostingDtos.CostDigestReconcileRequest;
import com.sms.costing.CostingDtos.CostDigestReconcileResult;
import com.sms.costing.CostingDtos.CostReconciliationAlertDto;
import com.sms.costing.CostingDtos.CostSnapshotDto;
import com.sms.costing.CostingDtos.CreateOpeningCostRequest;
import com.sms.costing.CostingDtos.CreatePurchaseCostReferenceRequest;
import com.sms.costing.CostingDtos.DecisionRequest;
import com.sms.costing.CostingDtos.OpeningCostEntryDto;
import com.sms.costing.CostingDtos.PurchaseCostReferenceDto;
import com.sms.costing.CostingDtos.UnitCostBasisDto;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Staff-only endpoints for unit cost basis, immutable PMS cost snapshots, opening entries & purchase references. */
@RestController
@RequestMapping("/api/costs")
@RequiredArgsConstructor
public class CostingController {

    private final UnitCostBasisService unitCostBasisService;
    private final CostSnapshotIngestionService snapshotService;
    private final OpeningCostAndPolicyService openingCostService;

    @GetMapping("/units/{stockUnitId}")
    @PreAuthorize("hasAuthority('COST_VIEW')")
    public UnitCostBasisDto unitCostBasis(@PathVariable UUID stockUnitId) {
        return unitCostBasisService.resolveForStockUnit(stockUnitId);
    }

    @GetMapping("/snapshots")
    @PreAuthorize("hasAuthority('COST_VIEW')")
    public List<CostSnapshotDto> listSnapshots(@RequestParam(required = false) String item,
                                               @RequestParam(required = false) String lot,
                                               @RequestParam(required = false) String factory) {
        return snapshotService.listSnapshots(item, lot, factory);
    }

    @GetMapping("/alerts")
    @PreAuthorize("hasAuthority('COST_VIEW')")
    public List<CostReconciliationAlertDto> listAlerts(@RequestParam(required = false) String status) {
        return snapshotService.listAlerts(status);
    }

    @PostMapping("/reconcile")
    @PreAuthorize("hasAuthority('COST_MANAGE')")
    public CostDigestReconcileResult reconcile(@Valid @RequestBody CostDigestReconcileRequest req) {
        return snapshotService.reconcileWithPartnerDigest(req.partnerCode(), req.factoryRef(), req.from());
    }

    @GetMapping("/opening-entries")
    @PreAuthorize("hasAuthority('COST_VIEW')")
    public List<OpeningCostEntryDto> listOpeningEntries() {
        return openingCostService.listOpeningEntries();
    }

    @PostMapping("/opening-entries")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('COST_MANAGE')")
    public OpeningCostEntryDto createOpeningEntry(@Valid @RequestBody CreateOpeningCostRequest req,
                                                  @AuthenticationPrincipal SmsUserPrincipal principal) {
        return openingCostService.createOpeningEntry(req, principal.employeeId());
    }

    @PostMapping("/opening-entries/{id}/approve")
    @PreAuthorize("hasAuthority('COST_APPROVE')")
    public OpeningCostEntryDto approveOpeningEntry(@PathVariable UUID id,
                                                   @RequestBody DecisionRequest req,
                                                   @AuthenticationPrincipal SmsUserPrincipal principal) {
        return openingCostService.decideOpeningEntry(id, req.approve(), principal.employeeId());
    }

    @GetMapping("/purchase-references")
    @PreAuthorize("hasAuthority('COST_VIEW')")
    public List<PurchaseCostReferenceDto> listPurchaseReferences() {
        return openingCostService.listPurchaseReferences();
    }

    @PostMapping("/purchase-references")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('COST_MANAGE')")
    public PurchaseCostReferenceDto createPurchaseReference(@Valid @RequestBody CreatePurchaseCostReferenceRequest req,
                                                            @AuthenticationPrincipal SmsUserPrincipal principal) {
        return openingCostService.createPurchaseReference(req, principal.employeeId());
    }

    @PostMapping("/purchase-references/{id}/submit")
    @PreAuthorize("hasAuthority('COST_MANAGE')")
    public PurchaseCostReferenceDto submitPurchaseReference(@PathVariable UUID id) {
        return openingCostService.submitPurchaseReference(id);
    }

    @PostMapping("/purchase-references/{id}/approve")
    @PreAuthorize("hasAuthority('COST_APPROVE')")
    public PurchaseCostReferenceDto approvePurchaseReference(@PathVariable UUID id,
                                                             @RequestBody DecisionRequest req,
                                                             @AuthenticationPrincipal SmsUserPrincipal principal) {
        return openingCostService.approvePurchaseReference(id, req.approve(), principal.employeeId());
    }
}
