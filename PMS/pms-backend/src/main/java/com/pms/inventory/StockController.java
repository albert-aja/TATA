package com.pms.inventory;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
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

    StockController(StockQueryService service) {
        this.service = service;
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
}
