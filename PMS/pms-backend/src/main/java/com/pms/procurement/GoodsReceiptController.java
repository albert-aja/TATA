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
@RequestMapping("/api/v1/goods-receipts")
class GoodsReceiptController {

    private final GoodsReceiptService service;

    GoodsReceiptController(GoodsReceiptService service) {
        this.service = service;
    }

    @GetMapping @PreAuthorize("hasAuthority('PROC_VIEW')")
    ResponseEntity<List<ReceiptSummary>> list(@RequestParam(required = false) String status, @RequestParam(required = false) UUID warehouseId,
                                              @RequestParam(required = false) UUID poId,
                                              @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size) {
        return Pagination.paged(service.list(status, warehouseId, poId, 1000), page, size);
    }

    @GetMapping("/po-lines") @PreAuthorize("hasAuthority('INV_RECEIVE')")
    PoReceiving poLines(@RequestParam UUID poId) { return service.poForReceiving(poId); }

    @GetMapping("/{id}") @PreAuthorize("hasAuthority('PROC_VIEW')")
    ReceiptResponse get(@PathVariable UUID id) { return service.get(id); }

    /** Idempotency-Key is optional here (a draft has no stock effect) but honoured when sent: a repeat returns the original with duplicate = true (200). */
    @PostMapping @PreAuthorize("hasAuthority('INV_RECEIVE')")
    ResponseEntity<ReceiptResponse> create(@RequestHeader(value = "Idempotency-Key", required = false) UUID key, @Valid @RequestBody ReceiptRequest req) {
        ReceiptResponse res = service.create(req, key);
        ResponseEntity.BodyBuilder b = ResponseEntity.status(res.duplicate() ? HttpStatus.OK : HttpStatus.CREATED);
        if (res.duplicate()) {
            b.header(IdempotencyService.HEADER_REPLAYED, "true");
        }
        return b.body(res);
    }

    @PutMapping("/{id}") @PreAuthorize("hasAuthority('INV_RECEIVE')")
    ReceiptResponse update(@PathVariable UUID id, @Valid @RequestBody ReceiptRequest req) { return service.update(id, req); }

    @PostMapping("/{id}/post") @PreAuthorize("hasAuthority('INV_RECEIVE')")
    ReceiptResponse post(@PathVariable UUID id, @RequestHeader("Idempotency-Key") UUID key) { return service.post(id, key); }

    @PostMapping("/{id}/cancel") @PreAuthorize("hasAuthority('INV_RECEIVE')")
    ReceiptResponse cancel(@PathVariable UUID id) { return service.cancel(id); }
}
