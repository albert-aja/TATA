package com.pms.inventory;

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
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/putaway-tasks")
class PutawayController {

    private final PutawayService service;

    PutawayController(PutawayService service) {
        this.service = service;
    }

    @GetMapping @PreAuthorize("hasAuthority('INV_VIEW')")
    ResponseEntity<List<PutawaySummary>> list(@RequestParam(required = false) String status, @RequestParam(required = false) UUID warehouseId,
                                              @RequestParam(required = false) UUID palletId,
                                              @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size) {
        return Pagination.paged(service.list(status, warehouseId, palletId, 1000), page, size);
    }

    @GetMapping("/{id}") @PreAuthorize("hasAuthority('INV_VIEW')")
    PutawayResponse get(@PathVariable UUID id) { return service.get(id); }

    /** Idempotency-Key is optional (a task moves no stock) but honoured when sent: a repeat returns the original with duplicate = true (200). */
    @PostMapping @PreAuthorize("hasAuthority('INV_PUTAWAY')")
    ResponseEntity<PutawayResponse> create(@RequestHeader(value = "Idempotency-Key", required = false) UUID key, @Valid @RequestBody PutawayRequest req) {
        PutawayResponse res = service.create(req, key);
        ResponseEntity.BodyBuilder b = ResponseEntity.status(res.duplicate() ? HttpStatus.OK : HttpStatus.CREATED);
        if (res.duplicate()) {
            b.header(IdempotencyService.HEADER_REPLAYED, "true");
        }
        return b.body(res);
    }

    @PostMapping("/{id}/cancel") @PreAuthorize("hasAuthority('INV_PUTAWAY')")
    PutawayResponse cancel(@PathVariable UUID id) { return service.cancel(id); }

    /** Moves stock, so the Idempotency-Key header is required (400 without it). */
    @PostMapping("/{id}/complete") @PreAuthorize("hasAuthority('INV_PUTAWAY')")
    PutawayResponse complete(@PathVariable UUID id, @RequestHeader("Idempotency-Key") UUID key) { return service.complete(id, key); }
}
