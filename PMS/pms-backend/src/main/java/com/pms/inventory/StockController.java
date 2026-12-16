package com.pms.inventory;

import com.pms.platform.web.Pagination;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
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

    private static final Map<String, Comparator<StockRow>> STOCK_SORTS = Map.of(
            "itemCode", Comparator.comparing(StockRow::itemCode, Comparator.nullsLast(String::compareToIgnoreCase)),
            "warehouseId", Comparator.comparing(StockRow::warehouseId, Comparator.nullsLast(UUID::compareTo)),
            "qtyOnHand", Comparator.comparing(StockRow::qtyOnHand, Comparator.nullsLast(java.math.BigDecimal::compareTo)),
            "qtyAvailable", Comparator.comparing(StockRow::qtyAvailable, Comparator.nullsLast(java.math.BigDecimal::compareTo)));

    private final StockQueryService service;
    private final ReservationService reservations;

    StockController(StockQueryService service, ReservationService reservations) {
        this.service = service;
        this.reservations = reservations;
    }

    @GetMapping("/stock")
    ResponseEntity<List<StockRow>> stock(@RequestParam(required = false) UUID factoryId, @RequestParam(required = false) UUID warehouseId,
                                         @RequestParam(required = false) UUID binId, @RequestParam(required = false) UUID itemId,
                                         @RequestParam(required = false) UUID lotId, @RequestParam(required = false) String inventoryClass,
                                         @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size,
                                         @RequestParam(required = false) List<String> sort) {
        return Pagination.paged(service.stock(factoryId, warehouseId, binId, itemId, lotId, inventoryClass), page, size, sort, STOCK_SORTS);
    }

    @GetMapping("/stock/ledger")
    ResponseEntity<List<LedgerRow>> ledger(@RequestParam(required = false) UUID factoryId, @RequestParam(required = false) UUID warehouseId,
                                           @RequestParam(required = false) UUID itemId, @RequestParam(required = false) Instant from,
                                           @RequestParam(required = false) Instant to, @RequestParam(defaultValue = "50") int limit,
                                           @RequestParam(required = false) String after) {
        int safeLimit = Pagination.clampSize(limit);
        List<LedgerRow> rows = service.ledger(factoryId, warehouseId, itemId, from, to, safeLimit, after);
        return Pagination.keyset(rows, safeLimit, r -> r.occurredAt().toString() + "|" + r.id());
    }

    @GetMapping("/stock/reconcile")
    List<Mismatch> reconcile(@RequestParam UUID factoryId) { return service.reconcile(factoryId); }

    @GetMapping("/lots")
    ResponseEntity<List<LotRow>> lots(@RequestParam(required = false) UUID itemId,
                                      @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size) {
        return Pagination.paged(service.lots(itemId), page, size);
    }

    @GetMapping("/serials")
    ResponseEntity<List<SerialRow>> serials(@RequestParam(required = false) UUID itemId, @RequestParam(required = false) String serialNo,
                                            @RequestParam(required = false) UUID warehouseId,
                                            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size) {
        return Pagination.paged(service.serials(itemId, serialNo, warehouseId), page, size);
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
