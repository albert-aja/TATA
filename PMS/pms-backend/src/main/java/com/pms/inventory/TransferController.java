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
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/transfers")
class TransferController {

    private final TransferService service;

    TransferController(TransferService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('INV_VIEW')")
    ResponseEntity<List<TransferSummary>> list(@RequestParam(required = false) String status,
                                               @RequestParam(required = false) UUID warehouseId,
                                               @RequestParam(defaultValue = "0") int page,
                                               @RequestParam(defaultValue = "50") int size) {
        return Pagination.paged(service.list(status, warehouseId, 1000), page, size);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('INV_VIEW')")
    TransferResponse get(@PathVariable UUID id) {
        return service.get(id);
    }

    @PostMapping
    @PreAuthorize("hasAuthority('INV_TRANSFER')")
    ResponseEntity<TransferResponse> create(@RequestHeader(value = "Idempotency-Key", required = false) UUID key,
                                            @Valid @RequestBody TransferRequest req) {
        TransferResponse res = service.create(req, key);
        return ResponseEntity.status(res.duplicate() ? HttpStatus.OK : HttpStatus.CREATED).body(res);
    }

    @PostMapping("/{id}/post")
    @PreAuthorize("hasAuthority('INV_TRANSFER')")
    TransferResponse post(@PathVariable UUID id, @RequestHeader("Idempotency-Key") UUID key) {
        return service.post(id, key);
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasAuthority('INV_TRANSFER')")
    TransferResponse cancel(@PathVariable UUID id) {
        return service.cancel(id);
    }
}
