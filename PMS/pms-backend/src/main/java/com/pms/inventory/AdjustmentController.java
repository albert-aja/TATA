package com.pms.inventory;

import com.pms.platform.web.Pagination;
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
@RequestMapping("/api/v1/adjustments")
class AdjustmentController {

    private final AdjustmentService service;

    AdjustmentController(AdjustmentService service) {
        this.service = service;
    }

    @GetMapping @PreAuthorize("hasAuthority('INV_VIEW')")
    ResponseEntity<List<AdjustmentSummary>> list(@RequestParam(required = false) String status, @RequestParam(required = false) UUID warehouseId,
                                                 @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size) {
        return Pagination.paged(service.list(status, warehouseId), page, size);
    }

    @GetMapping("/{id}") @PreAuthorize("hasAuthority('INV_VIEW')")
    AdjustmentResponse get(@PathVariable UUID id) { return service.get(id); }

    @PostMapping @ResponseStatus(HttpStatus.CREATED) @PreAuthorize("hasAuthority('INV_ADJUST')")
    AdjustmentResponse create(@Valid @RequestBody AdjustmentRequest req) { return service.create(req); }

    @PutMapping("/{id}") @PreAuthorize("hasAuthority('INV_ADJUST')")
    AdjustmentResponse update(@PathVariable UUID id, @Valid @RequestBody AdjustmentRequest req) { return service.update(id, req); }

    @PostMapping("/{id}/submit") @PreAuthorize("hasAuthority('INV_ADJUST')")
    AdjustmentResponse submit(@PathVariable UUID id) { return service.submit(id); }

    @PostMapping("/{id}/approve") @PreAuthorize("hasAuthority('INV_ADJUST_APPROVE')")
    AdjustmentResponse approve(@PathVariable UUID id, @Valid @RequestBody(required = false) DecisionRequest req) {
        return service.approve(id, req == null ? null : req.note());
    }

    @PostMapping("/{id}/reject") @PreAuthorize("hasAuthority('INV_ADJUST_APPROVE')")
    AdjustmentResponse reject(@PathVariable UUID id, @Valid @RequestBody RejectRequest req) { return service.reject(id, req.note()); }

    @PostMapping("/{id}/cancel") @PreAuthorize("hasAuthority('INV_ADJUST')")
    AdjustmentResponse cancel(@PathVariable UUID id) { return service.cancel(id); }
}
