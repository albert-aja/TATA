package com.pms.inventory;

import com.pms.platform.idempotency.IdempotencyService;
import com.pms.platform.web.Pagination;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/adjustments")
class AdjustmentController {

    private final AdjustmentService service;
    private final IdempotencyService idempotency;

    AdjustmentController(AdjustmentService service, IdempotencyService idempotency) {
        this.service = service;
        this.idempotency = idempotency;
    }

    @GetMapping @PreAuthorize("hasAuthority('INV_VIEW')")
    ResponseEntity<List<AdjustmentSummary>> list(@RequestParam(required = false) String status, @RequestParam(required = false) UUID warehouseId,
                                                 @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size) {
        return Pagination.paged(service.list(status, warehouseId), page, size);
    }

    @GetMapping("/{id}") @PreAuthorize("hasAuthority('INV_VIEW')")
    AdjustmentResponse get(@PathVariable UUID id) { return service.get(id); }

    @PostMapping @PreAuthorize("hasAuthority('INV_ADJUST')")
    ResponseEntity<AdjustmentResponse> create(@RequestHeader(value = "Idempotency-Key", required = false) UUID key,
                                              @Valid @RequestBody AdjustmentRequest req) {
        return idempotency.execute("adjustment.create", key, req, 201, "adjustment",
                AdjustmentResponse::id, AdjustmentResponse.class, () -> service.create(req));
    }

    @PutMapping("/{id}") @PreAuthorize("hasAuthority('INV_ADJUST')")
    AdjustmentResponse update(@PathVariable UUID id, @Valid @RequestBody AdjustmentRequest req) { return service.update(id, req); }

    @PostMapping("/{id}/submit") @PreAuthorize("hasAuthority('INV_ADJUST')")
    ResponseEntity<AdjustmentResponse> submit(@PathVariable UUID id,
                                              @RequestHeader(value = "Idempotency-Key", required = false) UUID key) {
        return idempotency.execute("adjustment.submit", key, Map.of("id", id), 200, "adjustment",
                AdjustmentResponse::id, AdjustmentResponse.class, () -> service.submit(id));
    }

    @PostMapping("/{id}/approve") @PreAuthorize("hasAuthority('INV_ADJUST_APPROVE')")
    ResponseEntity<AdjustmentResponse> approve(@PathVariable UUID id,
                                               @RequestHeader("Idempotency-Key") UUID key,
                                               @Valid @RequestBody(required = false) DecisionRequest req) {
        String note = req == null ? null : req.note();
        return idempotency.execute("adjustment.approve", key, Map.of("id", id, "note", note == null ? "" : note),
                200, "adjustment", AdjustmentResponse::id, AdjustmentResponse.class, () -> service.approve(id, note));
    }

    @PostMapping("/{id}/reject") @PreAuthorize("hasAuthority('INV_ADJUST_APPROVE')")
    ResponseEntity<AdjustmentResponse> reject(@PathVariable UUID id,
                                              @RequestHeader(value = "Idempotency-Key", required = false) UUID key,
                                              @Valid @RequestBody RejectRequest req) {
        return idempotency.execute("adjustment.reject", key, Map.of("id", id, "note", req.note()),
                200, "adjustment", AdjustmentResponse::id, AdjustmentResponse.class, () -> service.reject(id, req.note()));
    }

    @PostMapping("/{id}/cancel") @PreAuthorize("hasAuthority('INV_ADJUST')")
    ResponseEntity<AdjustmentResponse> cancel(@PathVariable UUID id,
                                              @RequestHeader(value = "Idempotency-Key", required = false) UUID key) {
        return idempotency.execute("adjustment.cancel", key, Map.of("id", id),
                200, "adjustment", AdjustmentResponse::id, AdjustmentResponse.class, () -> service.cancel(id));
    }
}
