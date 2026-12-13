package com.pms.cost;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/cost")
class OverheadController {

    private final OverheadService service;

    OverheadController(OverheadService service) {
        this.service = service;
    }

    @GetMapping("/overhead-pools")
    @PreAuthorize("hasAuthority('COST_VIEW')")
    List<OverheadPoolResponse> listPools(@RequestParam(required = false) UUID factoryId) {
        return service.listPools(factoryId);
    }

    @PostMapping("/overhead-pools")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('COST_OVERHEAD_CONFIG')")
    OverheadPoolResponse createPool(@Valid @RequestBody OverheadPoolRequest req) {
        return service.createPool(req);
    }

    @PatchMapping("/overhead-pools/{id}/active")
    @PreAuthorize("hasAuthority('COST_OVERHEAD_CONFIG')")
    OverheadPoolResponse setPoolActive(@PathVariable UUID id, @RequestBody OverheadPoolActiveRequest req) {
        return service.setPoolActive(id, req.active());
    }

    @GetMapping("/overhead-rules")
    @PreAuthorize("hasAuthority('COST_VIEW')")
    List<OverheadRuleResponse> listRules(@RequestParam(required = false) UUID factoryId,
                                         @RequestParam(required = false) UUID poolId,
                                         @RequestParam(required = false) String status) {
        return service.listRules(factoryId, poolId, status);
    }

    @GetMapping("/overhead-rules/{id}/history")
    @PreAuthorize("hasAuthority('COST_VIEW')")
    List<LifecycleHistoryResponse> ruleHistory(@PathVariable UUID id) {
        return service.ruleHistory(id);
    }

    @PostMapping("/overhead-pools/{poolId}/rules")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('COST_OVERHEAD_CONFIG')")
    OverheadRuleResponse createRule(@PathVariable UUID poolId, @Valid @RequestBody OverheadRuleRequest req) {
        return service.createRule(poolId, req);
    }

    @PutMapping("/overhead-rules/{id}")
    @PreAuthorize("hasAuthority('COST_OVERHEAD_CONFIG')")
    OverheadRuleResponse updateRule(@PathVariable UUID id, @Valid @RequestBody OverheadRuleRequest req) {
        return service.updateRule(id, req);
    }

    @PostMapping("/overhead-rules/{id}/submit")
    @PreAuthorize("hasAuthority('COST_OVERHEAD_CONFIG')")
    OverheadRuleResponse submitRule(@PathVariable UUID id) {
        return service.submitRule(id);
    }

    @PostMapping("/overhead-rules/{id}/approve")
    @PreAuthorize("hasAuthority('COST_STD_APPROVE')")
    OverheadRuleResponse approveRule(@PathVariable UUID id) {
        return service.approveRule(id);
    }

    @PostMapping("/overhead-rules/{id}/reject")
    @PreAuthorize("hasAuthority('COST_STD_APPROVE')")
    OverheadRuleResponse rejectRule(@PathVariable UUID id, @Valid @RequestBody RejectRequest req) {
        return service.rejectRule(id, req);
    }
}
