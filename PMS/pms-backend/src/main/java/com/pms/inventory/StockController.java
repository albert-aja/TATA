package com.pms.inventory;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
@PreAuthorize("hasAuthority('INV_VIEW')")
class StockController {

    private final StockQueryService service;
    private final ReservationService reservations;

    StockController(StockQueryService service, ReservationService reservations) {
        this.service = service;
        this.reservations = reservations;
    }

    @GetMapping("/stock")
    List<StockRow> stock(@RequestParam(required = false) UUID factoryId, @RequestParam(required = false) UUID warehouseId,
                         @RequestParam(required = false) UUID binId, @RequestParam(required = false) UUID itemId,
                         @RequestParam(required = false) UUID lotId, @RequestParam(required = false) String inventoryClass) {
        return service.stock(factoryId, warehouseId, binId, itemId, lotId, inventoryClass);
    }

    @GetMapping("/stock/ledger")
    List<LedgerRow> ledger(@RequestParam(required = false) UUID factoryId, @RequestParam(required = false) UUID warehouseId,
                           @RequestParam(required = false) UUID itemId, @RequestParam(required = false) Instant from,
                           @RequestParam(required = false) Instant to, @RequestParam(required = false) Integer limit) {
        return service.ledger(factoryId, warehouseId, itemId, from, to, limit);
    }

    @GetMapping("/stock/reconcile")
    List<Mismatch> reconcile(@RequestParam UUID factoryId) { return service.reconcile(factoryId); }

    @GetMapping("/lots")
    List<LotRow> lots(@RequestParam(required = false) UUID itemId) { return service.lots(itemId); }

    @GetMapping("/serials")
    List<SerialRow> serials(@RequestParam(required = false) UUID itemId, @RequestParam(required = false) String serialNo,
                            @RequestParam(required = false) UUID warehouseId) {
        return service.serials(itemId, serialNo, warehouseId);
    }

    @GetMapping("/reservations")
    ResponseEntity<List<ReservationService.ReservationView>> reservations(
            @RequestParam(required = false) UUID factoryId,
            @RequestParam(required = false) UUID warehouseId,
            @RequestParam(required = false) UUID itemId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) UUID sourceDocId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        ReservationService.PageResult res = reservations.listScoped(factoryId, warehouseId, itemId, status, sourceDocId, page, size);
        return ResponseEntity.ok()
                .header("X-Total-Count", String.valueOf(res.totalCount()))
                .body(res.items());
    }
}
