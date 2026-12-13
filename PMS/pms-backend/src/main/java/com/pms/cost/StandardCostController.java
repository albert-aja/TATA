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
@RequestMapping("/api/v1/cost/standards")
class StandardCostController {

    private final StandardCostService service;

    StandardCostController(StandardCostService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('COST_VIEW')")
    List<StandardCostSummaryResponse> list(@RequestParam(required = false) UUID factoryId,
                                           @RequestParam(required = false) UUID itemId,
                                           @RequestParam(required = false) String status) {
        return service.list(factoryId, itemId, status);
    }

    @GetMapping("/effective")
    @PreAuthorize("hasAuthority('COST_VIEW')")
    StandardCostDetailResponse effective(@RequestParam UUID factoryId,
                                         @RequestParam UUID itemId,
                                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
        return service.effectiveDetail(factoryId, itemId, asOf);
    }

    @GetMapping("/{revisionId}")
    @PreAuthorize("hasAuthority('COST_VIEW')")
    StandardCostDetailResponse get(@PathVariable UUID revisionId) {
        return service.get(revisionId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('COST_STD_PREPARE')")
    StandardCostDetailResponse createManual(@Valid @RequestBody StandardCostRevisionRequest req) {
        return service.createManual(req);
    }

    @PostMapping("/rollup")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('COST_STD_PREPARE')")
    StandardCostDetailResponse rollup(@Valid @RequestBody StandardCostRollupRequest req) {
        return service.rollupFromBom(req);
    }

    @PutMapping("/{revisionId}")
    @PreAuthorize("hasAuthority('COST_STD_PREPARE')")
    StandardCostDetailResponse updateDraft(@PathVariable UUID revisionId,
                                           @Valid @RequestBody StandardCostUpdateRequest req) {
        return service.updateDraft(revisionId, req);
    }

    @PostMapping("/{revisionId}/submit")
    @PreAuthorize("hasAuthority('COST_STD_PREPARE')")
    StandardCostDetailResponse submit(@PathVariable UUID revisionId) {
        return service.submit(revisionId);
    }

    @PostMapping("/{revisionId}/approve")
    @PreAuthorize("hasAuthority('COST_STD_APPROVE')")
    StandardCostDetailResponse approve(@PathVariable UUID revisionId) {
        return service.approve(revisionId);
    }

    @PostMapping("/{revisionId}/reject")
    @PreAuthorize("hasAuthority('COST_STD_APPROVE')")
    StandardCostDetailResponse reject(@PathVariable UUID revisionId, @Valid @RequestBody RejectRequest req) {
        return service.reject(revisionId, req);
    }
}
