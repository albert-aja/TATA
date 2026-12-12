package com.pms.wo;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Stock-changing calls need an Idempotency-Key; a repeat returns the original result with {@code duplicate = true}. */
@RestController
@RequestMapping("/api/v1/work-orders")
class WorkOrderExecutionController {

    private final WorkOrderExecutionService service;

    WorkOrderExecutionController(WorkOrderExecutionService service) {
        this.service = service;
    }

    @PostMapping("/{id}/start") @PreAuthorize("hasAuthority('WO_EXECUTE')")
    WorkOrderResponse start(@PathVariable UUID id, @RequestHeader(value = "Idempotency-Key", required = false) UUID key) {
        return service.start(id, key);
    }

    @PostMapping("/{id}/issues") @PreAuthorize("hasAuthority('WO_EXECUTE')")
    ExecutionResponse issue(@PathVariable UUID id, @RequestHeader("Idempotency-Key") UUID key, @Valid @RequestBody IssueRequest req) {
        return service.issue(id, key, req);
    }

    @PostMapping("/{id}/returns") @PreAuthorize("hasAuthority('WO_EXECUTE')")
    ExecutionResponse returns(@PathVariable UUID id, @RequestHeader("Idempotency-Key") UUID key, @Valid @RequestBody IssueRequest req) {
        return service.returnStock(id, key, req);
    }

    @PostMapping("/{id}/consumptions") @PreAuthorize("hasAuthority('WO_EXECUTE')")
    ExecutionResponse consume(@PathVariable UUID id, @RequestHeader("Idempotency-Key") UUID key, @Valid @RequestBody UseRequest req) {
        return service.consume(id, key, req);
    }

    @PostMapping("/{id}/scraps") @PreAuthorize("hasAuthority('WO_EXECUTE')")
    ExecutionResponse scrap(@PathVariable UUID id, @RequestHeader("Idempotency-Key") UUID key, @Valid @RequestBody UseRequest req) {
        return service.scrap(id, key, req);
    }

    @PostMapping("/{id}/outputs") @PreAuthorize("hasAuthority('WO_EXECUTE')")
    ExecutionResponse output(@PathVariable UUID id, @RequestHeader("Idempotency-Key") UUID key, @Valid @RequestBody OutputRequest req) {
        return service.output(id, key, req);
    }

    @PostMapping("/{id}/defects") @PreAuthorize("hasAuthority('WO_EXECUTE')")
    DefectExecutionResponse defect(@PathVariable UUID id, @RequestHeader("Idempotency-Key") UUID key, @Valid @RequestBody DefectRequest req) {
        return service.recordDefect(id, key, req);
    }

    @PostMapping("/{id}/complete") @PreAuthorize("hasAuthority('WO_EXECUTE')")
    WorkOrderResponse complete(@PathVariable UUID id, @RequestHeader(value = "Idempotency-Key", required = false) UUID key) {
        return service.complete(id, key);
    }

    @GetMapping("/{id}/movements") @PreAuthorize("hasAuthority('WO_VIEW')")
    List<MovementResponse> movements(@PathVariable UUID id) { return service.movements(id); }

    @GetMapping("/{id}/defects") @PreAuthorize("hasAuthority('WO_VIEW')")
    ResponseEntity<List<DefectResponse>> defects(@PathVariable UUID id,
                                                 @RequestParam(defaultValue = "0") int page,
                                                 @RequestParam(defaultValue = "50") int size) {
        WorkOrderExecutionService.DefectPage res = service.defects(id, page, size);
        return ResponseEntity.ok()
                .header("X-Total-Count", String.valueOf(res.totalCount()))
                .body(res.items());
    }

    @GetMapping("/{id}/genealogy") @PreAuthorize("hasAuthority('WO_VIEW')")
    GenealogyResponse genealogy(@PathVariable UUID id) { return service.genealogy(id); }

    @GetMapping("/trace") @PreAuthorize("hasAuthority('WO_VIEW')")
    ResponseEntity<List<TraceEntry>> trace(@RequestParam(required = false) UUID lotId,
                                           @RequestParam(required = false) String lotNo,
                                           @RequestParam(required = false) String serialNo,
                                           @RequestParam(required = false) String palletCode,
                                           @RequestParam(defaultValue = "0") int page,
                                           @RequestParam(defaultValue = "50") int size) {
        WorkOrderExecutionService.TracePage res = service.trace(lotId, lotNo, serialNo, palletCode, page, size);
        return ResponseEntity.ok()
                .header("X-Total-Count", String.valueOf(res.totalCount()))
                .body(res.items());
    }
}
