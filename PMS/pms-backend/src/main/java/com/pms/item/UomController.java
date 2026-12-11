package com.pms.item;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
class UomController {

    private final UomService service;

    UomController(UomService service) {
        this.service = service;
    }

    @GetMapping("/uoms") @PreAuthorize("hasAuthority('ITEM_VIEW')")
    List<UomResponse> uoms() { return service.listUoms(); }

    @PostMapping("/uoms") @ResponseStatus(HttpStatus.CREATED) @PreAuthorize("hasAuthority('ITEM_MANAGE')")
    UomResponse createUom(@Valid @RequestBody UomRequest req) { return service.createUom(req); }

    @GetMapping("/uom-conversions") @PreAuthorize("hasAuthority('ITEM_VIEW')")
    List<ConversionResponse> conversions(@RequestParam(required = false) UUID itemId) { return service.listConversions(itemId); }

    @PostMapping("/uom-conversions") @ResponseStatus(HttpStatus.CREATED) @PreAuthorize("hasAuthority('ITEM_MANAGE')")
    ConversionResponse createConversion(@Valid @RequestBody ConversionRequest req) { return service.createConversion(req); }
}
