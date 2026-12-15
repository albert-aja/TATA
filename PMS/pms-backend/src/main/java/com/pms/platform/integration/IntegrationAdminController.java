package com.pms.platform.integration;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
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
@RequestMapping("/api/v1/integration")
class IntegrationAdminController {

    private final IntegrationAdminService service;

    IntegrationAdminController(IntegrationAdminService service) {
        this.service = service;
    }

    @GetMapping("/partners")
    @PreAuthorize("hasAuthority('INTEG_VIEW')")
    List<PartnerResponse> partners() {
        return service.listPartners();
    }

    @PostMapping("/partners")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('INTEG_MANAGE')")
    PartnerResponse createPartner(@Valid @RequestBody PartnerRequest req) {
        return service.createPartner(req);
    }

    @PutMapping("/partners/{id}")
    @PreAuthorize("hasAuthority('INTEG_MANAGE')")
    PartnerResponse updatePartner(@PathVariable UUID id, @Valid @RequestBody PartnerRequest req) {
        return service.updatePartner(id, req);
    }

    @GetMapping("/outbox")
    @PreAuthorize("hasAuthority('INTEG_VIEW')")
    List<OutboxEventSummary> outbox(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String eventType,
            @RequestParam(defaultValue = "50") int limit) {
        return service.listOutbox(status, eventType, limit);
    }

    @PostMapping("/outbox/{id}/replay")
    @PreAuthorize("hasAuthority('INTEG_MANAGE')")
    OutboxEventSummary replay(@PathVariable UUID id) {
        return service.replayOutbox(id);
    }

    @GetMapping("/reconciliations")
    @PreAuthorize("hasAuthority('INTEG_VIEW')")
    List<ReconciliationResponse> reconciliations(
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "50") int limit) {
        return service.listReconciliations(status, limit);
    }

    @PostMapping("/reconciliations/{id}/resolve")
    @PreAuthorize("hasAuthority('INTEG_MANAGE')")
    ReconciliationResponse resolve(@PathVariable UUID id, @Valid @RequestBody ResolveReconciliationRequest req) {
        return service.resolveReconciliation(id, req.resolutionNote());
    }
}
