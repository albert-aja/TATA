package com.pms.wo;

import com.pms.inventory.ReservationService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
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
    ResponseEntity<List<WorkOrderSummary>> list(@RequestParam(required = false) String status,
                                                @RequestParam(required = false) UUID factoryId,
                                                @RequestParam(required = false) String q,
                                                @RequestParam(defaultValue = "0") int page,
                                                @RequestParam(defaultValue = "50") int size) {
        WorkOrderService.WorkOrderPage res = service.list(status, factoryId, q, page, size);
        return ResponseEntity.ok()
                .header("X-Total-Count", String.valueOf(res.totalCount()))
                .body(res.items());
    }

    @GetMapping("/{id}") @PreAuthorize("hasAuthority('WO_VIEW')")
    WorkOrderResponse get(@PathVariable UUID id) { return service.get(id); }

    @PostMapping @ResponseStatus(HttpStatus.CREATED) @PreAuthorize("hasAuthority('WO_MANAGE')")
    WorkOrderResponse create(@Valid @RequestBody WorkOrderRequest req) { return service.create(req); }

    @PutMapping("/{id}") @PreAuthorize("hasAuthority('WO_MANAGE')")
    WorkOrderResponse update(@PathVariable UUID id, @Valid @RequestBody WorkOrderRequest req) { return service.update(id, req); }

    @PostMapping("/{id}/release") @PreAuthorize("hasAuthority('WO_RELEASE')")
    WorkOrderResponse release(@PathVariable UUID id,
                              @RequestParam(defaultValue = "true") boolean reserve,
                              @RequestParam(required = false) UUID warehouseId) {
        return service.release(id, reserve, warehouseId);
    }

    @GetMapping("/{id}/reservations") @PreAuthorize("hasAuthority('WO_VIEW')")
    ResponseEntity<List<ReservationService.ReservationView>> reservations(@PathVariable UUID id,
                                                                          @RequestParam(defaultValue = "0") int page,
                                                                          @RequestParam(defaultValue = "50") int size) {
        ReservationService.PageResult res = service.listReservations(id, page, size);
        return ResponseEntity.ok()
                .header("X-Total-Count", String.valueOf(res.totalCount()))
                .body(res.items());
    }

    @PostMapping("/{id}/reservations") @PreAuthorize("hasAuthority('WO_RESERVE')")
    ReservationActionResponse reserve(@PathVariable UUID id, @Valid @RequestBody(required = false) ReserveRequest req) {
        return service.reserve(id, req);
    }

    @PostMapping("/{id}/reservations/release") @PreAuthorize("hasAuthority('WO_RESERVE')")
    WorkOrderResponse releaseReservations(@PathVariable UUID id, @Valid @RequestBody(required = false) OptionalReasonRequest req) {
        return service.releaseReservations(id, req == null ? null : req.reason());
    }

    @PostMapping("/{id}/hold") @PreAuthorize("hasAuthority('WO_MANAGE')")
    WorkOrderResponse hold(@PathVariable UUID id, @Valid @RequestBody ReasonRequest req) { return service.hold(id, req.reason()); }

    @PostMapping("/{id}/resume") @PreAuthorize("hasAuthority('WO_MANAGE')")
    WorkOrderResponse resume(@PathVariable UUID id) { return service.resume(id); }

    @PostMapping("/{id}/cancel") @PreAuthorize("hasAuthority('WO_MANAGE')")
    WorkOrderResponse cancel(@PathVariable UUID id, @Valid @RequestBody ReasonRequest req) { return service.cancel(id, req.reason()); }
}
