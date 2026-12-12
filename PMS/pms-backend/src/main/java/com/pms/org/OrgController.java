package com.pms.org;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
class OrgController {

    private final OrgService service;

    OrgController(OrgService service) {
        this.service = service;
    }

    @GetMapping("/legal-entities") @PreAuthorize("hasAuthority('ORG_VIEW')")
    List<LegalEntityResponse> legalEntities() { return service.listLegalEntities(); }

    @PostMapping("/legal-entities") @ResponseStatus(HttpStatus.CREATED) @PreAuthorize("hasAuthority('ORG_MANAGE')")
    LegalEntityResponse createLegalEntity(@Valid @RequestBody LegalEntityRequest req) { return service.createLegalEntity(req); }

    @GetMapping("/factories") @PreAuthorize("hasAuthority('ORG_VIEW')")
    List<FactoryResponse> factories() { return service.listFactories(); }

    @GetMapping("/factories/{id}") @PreAuthorize("hasAuthority('ORG_VIEW')")
    FactoryResponse factory(@PathVariable UUID id) { return service.getFactory(id); }

    @PostMapping("/factories") @ResponseStatus(HttpStatus.CREATED) @PreAuthorize("hasAuthority('ORG_MANAGE')")
    FactoryResponse createFactory(@Valid @RequestBody FactoryRequest req) { return service.createFactory(req); }

    @GetMapping("/factories/{id}/warehouses") @PreAuthorize("hasAuthority('ORG_VIEW')")
    List<WarehouseResponse> factoryWarehouses(@PathVariable UUID id) { return service.listWarehousesOfFactory(id); }

    @PostMapping("/factories/{id}/warehouses") @ResponseStatus(HttpStatus.CREATED) @PreAuthorize("hasAuthority('ORG_VIEW')")
    WarehouseResponse createWarehouse(@PathVariable UUID id, @Valid @RequestBody WarehouseRequest req) { return service.createWarehouse(id, req); }

    @GetMapping("/warehouses") @PreAuthorize("hasAuthority('ORG_VIEW')")
    List<WarehouseResponse> warehouses() { return service.listWarehouses(); }

    @GetMapping("/warehouses/{id}/bins") @PreAuthorize("hasAuthority('ORG_VIEW')")
    List<BinResponse> bins(@PathVariable UUID id) { return service.listBins(id); }

    @PostMapping("/warehouses/{id}/bins") @ResponseStatus(HttpStatus.CREATED) @PreAuthorize("hasAuthority('ORG_VIEW')")
    BinResponse createBin(@PathVariable UUID id, @Valid @RequestBody BinRequest req) { return service.createBin(id, req); }

    @GetMapping("/warehouses/{id}") @PreAuthorize("hasAuthority('ORG_VIEW')")
    WarehouseResponse warehouse(@PathVariable UUID id) { return service.getWarehouse(id); }
}
