package com.pms.inventory;

import com.pms.platform.web.Pagination;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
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
@RequestMapping("/api/v1")
class ShipmentController {

    private final ShipmentService service;

    ShipmentController(ShipmentService service) {
        this.service = service;
    }

    // ------------------------------------------------------------ Ship-to Parties
    @GetMapping("/ship-to-parties")
    @PreAuthorize("hasAuthority('SHIP_VIEW')")
    List<ShipToPartyResponse> listParties(@RequestParam(required = false) Boolean activeOnly,
                                          @RequestParam(required = false) String type) {
        return service.listParties(activeOnly, type);
    }

    @PostMapping("/ship-to-parties")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('SHIP_MANAGE')")
    ShipToPartyResponse createParty(@Valid @RequestBody ShipToPartyRequest req) {
        return service.createParty(req);
    }

    @PutMapping("/ship-to-parties/{id}")
    @PreAuthorize("hasAuthority('SHIP_MANAGE')")
    ShipToPartyResponse updateParty(@PathVariable UUID id, @Valid @RequestBody ShipToPartyRequest req) {
        return service.updateParty(id, req);
    }

    @PatchMapping("/ship-to-parties/{id}/active")
    @PreAuthorize("hasAuthority('SHIP_MANAGE')")
    ShipToPartyResponse setPartyActive(@PathVariable UUID id, @RequestBody ShipToPartyActiveRequest req) {
        return service.setPartyActive(id, req.active());
    }

    // ------------------------------------------------------------ Shipments
    @GetMapping("/shipments")
    @PreAuthorize("hasAuthority('SHIP_VIEW')")
    ResponseEntity<List<ShipmentSummaryResponse>> list(@RequestParam(required = false) UUID factoryId,
                                                       @RequestParam(required = false) UUID warehouseId,
                                                       @RequestParam(required = false) String status,
                                                       @RequestParam(required = false) String transferType,
                                                       @RequestParam(defaultValue = "0") int page,
                                                       @RequestParam(defaultValue = "50") int size) {
        return Pagination.paged(service.list(factoryId, warehouseId, status, transferType), page, size);
    }

    @GetMapping("/shipments/{id}")
    @PreAuthorize("hasAuthority('SHIP_VIEW')")
    ShipmentDetailResponse get(@PathVariable UUID id) {
        return service.get(id);
    }

    @PostMapping("/shipments")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('SHIP_MANAGE')")
    ShipmentDetailResponse create(@Valid @RequestBody ShipmentCreateRequest req,
                                  @RequestHeader(value = "Idempotency-Key", required = false) UUID key) {
        return service.create(req, key);
    }

    @PostMapping("/shipments/{id}/pick")
    @PreAuthorize("hasAuthority('SHIP_MANAGE')")
    ShipmentDetailResponse pick(@PathVariable UUID id) {
        return service.pick(id);
    }

    @PostMapping("/shipments/{id}/stage")
    @PreAuthorize("hasAuthority('SHIP_MANAGE')")
    ShipmentDetailResponse stage(@PathVariable UUID id) {
        return service.stage(id);
    }

    @PostMapping("/shipments/{id}/load")
    @PreAuthorize("hasAuthority('SHIP_MANAGE')")
    ShipmentDetailResponse load(@PathVariable UUID id, @Valid @RequestBody(required = false) LoadShipmentRequest req) {
        return service.load(id, req);
    }

    @PostMapping("/shipments/{id}/dispatch")
    @PreAuthorize("hasAuthority('SHIP_DISPATCH')")
    ShipmentDetailResponse dispatch(@PathVariable UUID id,
                                    @RequestHeader(value = "Idempotency-Key") UUID key) {
        return service.dispatch(id, key);
    }

    @PostMapping("/shipments/{id}/acknowledge-intercompany")
    @PreAuthorize("hasAuthority('SHIP_INTERCOMPANY')")
    ShipmentDetailResponse acknowledgeIntercompany(@PathVariable UUID id,
                                                   @Valid @RequestBody(required = false) IntercompanyAckRequest req) {
        return service.acknowledgeIntercompany(id, req);
    }

    @PostMapping("/shipments/{id}/confirm-receipt")
    @PreAuthorize("hasAuthority('SHIP_DISPATCH')")
    ShipmentDetailResponse confirmReceipt(@PathVariable UUID id,
                                          @Valid @RequestBody ConfirmReceiptRequest req,
                                          @RequestHeader(value = "Idempotency-Key") UUID key) {
        return service.confirmReceipt(id, req, key);
    }

    @PostMapping("/shipments/{id}/close")
    @PreAuthorize("hasAuthority('SHIP_DISPATCH')")
    ShipmentDetailResponse close(@PathVariable UUID id) {
        return service.close(id);
    }

    @PostMapping("/shipments/{id}/cancel")
    @PreAuthorize("hasAuthority('SHIP_MANAGE')")
    ShipmentDetailResponse cancel(@PathVariable UUID id) {
        return service.cancel(id);
    }
}
