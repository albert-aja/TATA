package com.pms.procurement;

import com.pms.procurement.SupplierReturnDtos.SupplierReturnDecisionRequest;
import com.pms.procurement.SupplierReturnDtos.SupplierReturnPage;
import com.pms.procurement.SupplierReturnDtos.SupplierReturnReasonRequest;
import com.pms.procurement.SupplierReturnDtos.SupplierReturnRequest;
import com.pms.procurement.SupplierReturnDtos.SupplierReturnResponse;
import com.pms.procurement.SupplierReturnDtos.SupplierReturnSummary;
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
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/supplier-returns")
class SupplierReturnController {

    private final SupplierReturnService service;

    SupplierReturnController(SupplierReturnService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('PROC_VIEW')")
    ResponseEntity<List<SupplierReturnSummary>> list(@RequestParam(required = false) UUID factoryId,
                                                     @RequestParam(required = false) UUID warehouseId,
                                                     @RequestParam(required = false) UUID supplierId,
                                                     @RequestParam(required = false) String status,
                                                     @RequestParam(required = false) UUID ncrId,
                                                     @RequestParam(defaultValue = "0") int page,
                                                     @RequestParam(defaultValue = "50") int size) {
        SupplierReturnPage<SupplierReturnSummary> res = service.list(factoryId, warehouseId, supplierId, status, ncrId, page, size);
        return ResponseEntity.ok().header("X-Total-Count", String.valueOf(res.totalCount())).body(res.items());
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('PROC_VIEW')")
    SupplierReturnResponse get(@PathVariable UUID id) {
        return service.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('PROC_MANAGE')")
    SupplierReturnResponse create(@Valid @RequestBody SupplierReturnRequest req,
                                  @RequestHeader(value = "Idempotency-Key", required = false) UUID commandId) {
        return service.create(req, commandId);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('PROC_MANAGE')")
    SupplierReturnResponse update(@PathVariable UUID id, @Valid @RequestBody SupplierReturnRequest req) {
        return service.update(id, req);
    }

    @PostMapping("/{id}/submit")
    @PreAuthorize("hasAuthority('PROC_MANAGE')")
    SupplierReturnResponse submit(@PathVariable UUID id) {
        return service.submit(id);
    }

    @PostMapping("/{id}/approve")
    @PreAuthorize("hasAuthority('PROC_APPROVE')")
    SupplierReturnResponse approve(@PathVariable UUID id, @RequestBody(required = false) SupplierReturnDecisionRequest req) {
        return service.approve(id, req);
    }

    @PostMapping("/{id}/reject")
    @PreAuthorize("hasAuthority('PROC_APPROVE')")
    SupplierReturnResponse reject(@PathVariable UUID id, @Valid @RequestBody SupplierReturnReasonRequest req) {
        return service.reject(id, req);
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasAuthority('PROC_MANAGE')")
    SupplierReturnResponse cancel(@PathVariable UUID id, @Valid @RequestBody SupplierReturnReasonRequest req) {
        return service.cancel(id, req);
    }

    @PostMapping("/{id}/dispatch")
    @PreAuthorize("hasAuthority('INV_RECEIVE')")
    SupplierReturnResponse dispatch(@PathVariable UUID id, @RequestHeader("Idempotency-Key") UUID commandId) {
        return service.dispatch(id, commandId);
    }

    @PostMapping("/{id}/close")
    @PreAuthorize("hasAuthority('PROC_MANAGE')")
    SupplierReturnResponse close(@PathVariable UUID id) {
        return service.close(id);
    }
}
