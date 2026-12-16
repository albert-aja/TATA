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
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/stock-counts")
class StockCountController {

    private final StockCountService service;

    StockCountController(StockCountService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('INV_VIEW')")
    ResponseEntity<List<StockCountSummary>> list(@RequestParam(required = false) String status,
                                                 @RequestParam(required = false) UUID warehouseId,
                                                 @RequestParam(defaultValue = "0") int page,
                                                 @RequestParam(defaultValue = "50") int size) {
        return Pagination.paged(service.list(status, warehouseId, 1000), page, size);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('INV_VIEW')")
    StockCountResponse get(@PathVariable UUID id) {
        return service.get(id);
    }

    @PostMapping
    @PreAuthorize("hasAuthority('INV_COUNT')")
    ResponseEntity<StockCountResponse> create(@RequestHeader(value = "Idempotency-Key", required = false) UUID key,
                                              @Valid @RequestBody CreateStockCountRequest req) {
        StockCountResponse res = service.create(req, key);
        return ResponseEntity.status(res.duplicate() ? HttpStatus.OK : HttpStatus.CREATED).body(res);
    }

    @PutMapping("/{id}/lines")
    @PreAuthorize("hasAuthority('INV_COUNT')")
    StockCountResponse recordLines(@PathVariable UUID id,
                                   @RequestHeader(value = "Idempotency-Key", required = false) UUID key,
                                   @Valid @RequestBody RecordCountLinesRequest req) {
        return service.recordLines(id, req, key);
    }

    @PostMapping("/{id}/submit")
    @PreAuthorize("hasAuthority('INV_COUNT')")
    StockCountResponse submit(@PathVariable UUID id) {
        return service.submit(id);
    }

    @PostMapping("/{id}/approve")
    @PreAuthorize("hasAuthority('INV_COUNT_APPROVE')")
    StockCountResponse approve(@PathVariable UUID id,
                               @RequestHeader("Idempotency-Key") UUID key,
                               @Valid @RequestBody(required = false) CountDecisionRequest req) {
        return service.approve(id, req == null ? null : req.note(), key);
    }

    @PostMapping("/{id}/reject")
    @PreAuthorize("hasAuthority('INV_COUNT_APPROVE')")
    StockCountResponse reject(@PathVariable UUID id, @Valid @RequestBody(required = false) CountRejectRequest req) {
        return service.reject(id, req == null ? null : req.note());
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasAuthority('INV_COUNT')")
    StockCountResponse cancel(@PathVariable UUID id) {
        return service.cancel(id);
    }
}
