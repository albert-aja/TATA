package com.pms.procurement;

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
@RequestMapping("/api/v1/goods-receipts")
class GoodsReceiptController {

    private final GoodsReceiptService service;

    GoodsReceiptController(GoodsReceiptService service) {
        this.service = service;
    }

    @GetMapping @PreAuthorize("hasAuthority('PROC_VIEW')")
    List<ReceiptSummary> list(@RequestParam(required = false) String status, @RequestParam(required = false) UUID warehouseId,
                              @RequestParam(required = false) UUID poId, @RequestParam(defaultValue = "200") int limit) {
        return service.list(status, warehouseId, poId, limit);
    }

    @GetMapping("/{id}") @PreAuthorize("hasAuthority('PROC_VIEW')")
    ReceiptResponse get(@PathVariable UUID id) { return service.get(id); }

    @PostMapping @ResponseStatus(HttpStatus.CREATED) @PreAuthorize("hasAuthority('INV_RECEIVE')")
    ReceiptResponse create(@Valid @RequestBody ReceiptRequest req) { return service.create(req); }

    @PutMapping("/{id}") @PreAuthorize("hasAuthority('INV_RECEIVE')")
    ReceiptResponse update(@PathVariable UUID id, @Valid @RequestBody ReceiptRequest req) { return service.update(id, req); }

    @PostMapping("/{id}/post") @PreAuthorize("hasAuthority('INV_RECEIVE')")
    ReceiptResponse post(@PathVariable UUID id) { return service.post(id); }

    @PostMapping("/{id}/cancel") @PreAuthorize("hasAuthority('INV_RECEIVE')")
    ReceiptResponse cancel(@PathVariable UUID id) { return service.cancel(id); }
}
