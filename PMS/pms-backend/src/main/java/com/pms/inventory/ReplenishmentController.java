package com.pms.inventory;

import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Factory-scoped low-stock replenishment signals produced by the scheduled reorder evaluator. */
@RestController
@RequestMapping("/api/v1/replenishment-signals")
class ReplenishmentController {

    private final ReplenishmentService service;

    ReplenishmentController(ReplenishmentService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('INV_VIEW')")
    ResponseEntity<List<ReplenishmentSignalResponse>> list(@RequestParam(required = false) UUID factoryId,
                                                           @RequestParam(required = false) String status,
                                                           @RequestParam(defaultValue = "0") int page,
                                                           @RequestParam(defaultValue = "50") int size) {
        ReplenishmentPage res = service.list(factoryId, status, page, size);
        return ResponseEntity.ok().header("X-Total-Count", String.valueOf(res.totalCount())).body(res.items());
    }

    @PostMapping("/{id}/acknowledge")
    @PreAuthorize("hasAnyAuthority('INV_ADJUST','PROC_MANAGE')")
    ReplenishmentSignalResponse acknowledge(@PathVariable UUID id) {
        return service.acknowledge(id);
    }
}
