package com.pms.cost;

import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/cost/rates")
class CostRateController {

    private final CostRateService service;

    CostRateController(CostRateService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('COST_VIEW')")
    List<CostRateResponse> list(@RequestParam(required = false) UUID factoryId,
                                @RequestParam(required = false) String rateType,
                                @RequestParam(required = false) String status) {
        return service.list(factoryId, rateType, status);
    }

    @GetMapping("/effective")
    @PreAuthorize("hasAuthority('COST_VIEW')")
    CostRateResponse effective(@RequestParam UUID factoryId,
                               @RequestParam String rateType,
                               @RequestParam(required = false) UUID workstationId,
                               @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
        return service.effective(factoryId, rateType, workstationId, asOf);
    }

    @GetMapping("/{id}/history")
    @PreAuthorize("hasAuthority('COST_VIEW')")
    List<LifecycleHistoryResponse> history(@PathVariable UUID id) {
        return service.history(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('COST_RATE_MANAGE')")
    CostRateResponse create(@Valid @RequestBody CostRateRequest req) {
        return service.create(req);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('COST_RATE_MANAGE')")
    CostRateResponse update(@PathVariable UUID id, @Valid @RequestBody CostRateUpdateRequest req) {
        return service.update(id, req);
    }

    @PostMapping("/{id}/submit")
    @PreAuthorize("hasAuthority('COST_RATE_MANAGE')")
    CostRateResponse submit(@PathVariable UUID id) {
        return service.submit(id);
    }

    @PostMapping("/{id}/approve")
    @PreAuthorize("hasAuthority('COST_STD_APPROVE')")
    CostRateResponse approve(@PathVariable UUID id) {
        return service.approve(id);
    }

    @PostMapping("/{id}/reject")
    @PreAuthorize("hasAuthority('COST_STD_APPROVE')")
    CostRateResponse reject(@PathVariable UUID id, @Valid @RequestBody RejectRequest req) {
        return service.reject(id, req);
    }
}
