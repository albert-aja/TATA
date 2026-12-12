package com.pms.wo;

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
@RequestMapping("/api/v1/work-orders")
class WorkOrderController {

    private final WorkOrderService service;

    WorkOrderController(WorkOrderService service) {
        this.service = service;
    }

    @GetMapping @PreAuthorize("hasAuthority('WO_VIEW')")
    List<WorkOrderSummary> list(@RequestParam(required = false) String status, @RequestParam(required = false) UUID factoryId, @RequestParam(required = false) String q) {
        return service.list(status, factoryId, q);
    }

    @GetMapping("/{id}") @PreAuthorize("hasAuthority('WO_VIEW')")
    WorkOrderResponse get(@PathVariable UUID id) { return service.get(id); }

    @PostMapping @ResponseStatus(HttpStatus.CREATED) @PreAuthorize("hasAuthority('WO_MANAGE')")
    WorkOrderResponse create(@Valid @RequestBody WorkOrderRequest req) { return service.create(req); }

    @PutMapping("/{id}") @PreAuthorize("hasAuthority('WO_MANAGE')")
    WorkOrderResponse update(@PathVariable UUID id, @Valid @RequestBody WorkOrderRequest req) { return service.update(id, req); }

    @PostMapping("/{id}/release") @PreAuthorize("hasAuthority('WO_RELEASE')")
    WorkOrderResponse release(@PathVariable UUID id) { return service.release(id); }

    @PostMapping("/{id}/hold") @PreAuthorize("hasAuthority('WO_MANAGE')")
    WorkOrderResponse hold(@PathVariable UUID id, @Valid @RequestBody ReasonRequest req) { return service.hold(id, req.reason()); }

    @PostMapping("/{id}/resume") @PreAuthorize("hasAuthority('WO_MANAGE')")
    WorkOrderResponse resume(@PathVariable UUID id) { return service.resume(id); }

    @PostMapping("/{id}/cancel") @PreAuthorize("hasAuthority('WO_MANAGE')")
    WorkOrderResponse cancel(@PathVariable UUID id, @Valid @RequestBody ReasonRequest req) { return service.cancel(id, req.reason()); }
}
