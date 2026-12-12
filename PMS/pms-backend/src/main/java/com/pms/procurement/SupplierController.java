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
@RequestMapping("/api/v1/suppliers")
class SupplierController {

    private final SupplierService service;

    SupplierController(SupplierService service) {
        this.service = service;
    }

    @GetMapping @PreAuthorize("hasAuthority('PROC_VIEW')")
    List<SupplierResponse> list(@RequestParam(required = false) Boolean active) { return service.list(active); }

    @GetMapping("/{id}") @PreAuthorize("hasAuthority('PROC_VIEW')")
    SupplierResponse get(@PathVariable UUID id) { return service.get(id); }

    @PostMapping @ResponseStatus(HttpStatus.CREATED) @PreAuthorize("hasAuthority('PROC_MANAGE')")
    SupplierResponse create(@Valid @RequestBody SupplierRequest req) { return service.create(req); }

    @PutMapping("/{id}") @PreAuthorize("hasAuthority('PROC_MANAGE')")
    SupplierResponse update(@PathVariable UUID id, @Valid @RequestBody SupplierUpdateRequest req) { return service.update(id, req); }

    @PostMapping("/{id}/deactivate") @PreAuthorize("hasAuthority('PROC_MANAGE')")
    SupplierResponse deactivate(@PathVariable UUID id) { return service.setActive(id, false); }

    @PostMapping("/{id}/activate") @PreAuthorize("hasAuthority('PROC_MANAGE')")
    SupplierResponse activate(@PathVariable UUID id) { return service.setActive(id, true); }
}
