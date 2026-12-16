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
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/pallets")
class PalletController {

    private final PalletService service;
    private final PalletContentService contents;

    PalletController(PalletService service, PalletContentService contents) {
        this.service = service;
        this.contents = contents;
    }

    @GetMapping @PreAuthorize("hasAuthority('INV_VIEW')")
    ResponseEntity<List<PalletSummary>> list(@RequestParam(required = false) UUID warehouseId, @RequestParam(required = false) String status,
                                             @RequestParam(required = false) String code,
                                             @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size) {
        return Pagination.paged(service.list(warehouseId, status, code, 1000), page, size);
    }

    @GetMapping("/{id}") @PreAuthorize("hasAuthority('INV_VIEW')")
    PalletResponse get(@PathVariable UUID id) { return service.get(id); }

    /** Idempotency-Key is optional (a new pallet holds no stock) but honoured when sent: a repeat returns the original with duplicate = true (200). */
    @PostMapping @PreAuthorize("hasAuthority('INV_PALLET')")
    ResponseEntity<PalletResponse> create(@RequestHeader(value = "Idempotency-Key", required = false) UUID key, @Valid @RequestBody PalletRequest req) {
        PalletResponse res = service.create(req, key);
        ResponseEntity.BodyBuilder b = ResponseEntity.status(res.duplicate() ? HttpStatus.OK : HttpStatus.CREATED);
        if (res.duplicate()) {
            b.header(IdempotencyService.HEADER_REPLAYED, "true");
        }
        return b.body(res);
    }

    @PutMapping("/{id}/contents") @PreAuthorize("hasAuthority('INV_PALLET')")
    PalletResponse replaceContents(@PathVariable UUID id, @Valid @RequestBody PalletContentsRequest req) { return contents.replace(id, req); }

    /** Logs a label print request (optional Idempotency-Key) and returns the label payload. */
    @PostMapping("/{id}/labels") @PreAuthorize("hasAuthority('INV_PALLET')")
    ResponseEntity<LabelResponse> label(@PathVariable UUID id, @RequestHeader(value = "Idempotency-Key", required = false) UUID key, @Valid @RequestBody(required = false) LabelRequest req) {
        LabelResponse res = service.printLabel(id, req == null ? new LabelRequest(null, null) : req, key);
        return ResponseEntity.status(res.duplicate() ? HttpStatus.OK : HttpStatus.CREATED).body(res);
    }

    @PostMapping("/{id}/close") @PreAuthorize("hasAuthority('INV_PALLET')")
    PalletResponse close(@PathVariable UUID id) { return service.close(id); }

    @PostMapping("/{id}/reopen") @PreAuthorize("hasAuthority('INV_PALLET')")
    PalletResponse reopen(@PathVariable UUID id) { return service.reopen(id); }
}
