package com.pms.procurement;

import com.pms.platform.idempotency.IdempotencyService;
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
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/purchase-orders")
class PurchaseOrderController {

    private final PurchaseOrderService service;

    PurchaseOrderController(PurchaseOrderService service) {
        this.service = service;
    }

    @GetMapping @PreAuthorize("hasAuthority('PROC_VIEW')")
    ResponseEntity<List<PoSummary>> list(@RequestParam(required = false) String status, @RequestParam(required = false) UUID factoryId,
                                         @RequestParam(required = false) UUID supplierId,
                                         @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size) {
        return Pagination.paged(service.list(status, factoryId, supplierId, 1000), page, size);
    }

    @GetMapping("/{id}") @PreAuthorize("hasAuthority('PROC_VIEW')")
    PoResponse get(@PathVariable UUID id) { return service.get(id); }

    /** Idempotency-Key is optional here (a draft has no stock effect) but honoured when sent: a repeat returns the original with duplicate = true (200). */
    @PostMapping @PreAuthorize("hasAuthority('PROC_MANAGE')")
    ResponseEntity<PoResponse> create(@RequestHeader(value = "Idempotency-Key", required = false) UUID key, @Valid @RequestBody PoRequest req) {
        PoResponse res = service.create(req, key);
        ResponseEntity.BodyBuilder b = ResponseEntity.status(res.duplicate() ? HttpStatus.OK : HttpStatus.CREATED);
        if (res.duplicate()) {
            b.header(IdempotencyService.HEADER_REPLAYED, "true");
        }
        return b.body(res);
    }

    @PutMapping("/{id}") @PreAuthorize("hasAuthority('PROC_MANAGE')")
    PoResponse update(@PathVariable UUID id, @Valid @RequestBody PoRequest req) { return service.update(id, req); }

    @PostMapping("/{id}/submit") @PreAuthorize("hasAuthority('PROC_MANAGE')")
    PoResponse submit(@PathVariable UUID id) { return service.submit(id); }

    @PostMapping("/{id}/approve") @PreAuthorize("hasAuthority('PROC_APPROVE')")
    PoResponse approve(@PathVariable UUID id, @Valid @RequestBody(required = false) PoDecisionRequest req) { return service.approve(id, req == null ? null : req.note()); }

    @PostMapping("/{id}/reject") @PreAuthorize("hasAuthority('PROC_APPROVE')")
    PoResponse reject(@PathVariable UUID id, @Valid @RequestBody PoRejectRequest req) { return service.reject(id, req.note()); }

    @PostMapping("/{id}/cancel") @PreAuthorize("hasAuthority('PROC_MANAGE')")
    PoResponse cancel(@PathVariable UUID id) { return service.cancel(id); }

    @PostMapping("/{id}/close") @PreAuthorize("hasAuthority('PROC_MANAGE')")
    PoResponse close(@PathVariable UUID id) { return service.close(id); }
}
