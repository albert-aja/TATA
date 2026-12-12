package com.pms.wo;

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

/** Workstation downtime categories and idempotent start/stop event endpoints. */
@RestController
@RequestMapping("/api/v1")
class DowntimeController {

    private final DowntimeService service;

    DowntimeController(DowntimeService service) {
        this.service = service;
    }

    @GetMapping("/downtime-categories")
    @PreAuthorize("hasAnyAuthority('DOWNTIME_VIEW','DOWNTIME_MANAGE')")
    List<DowntimeCategoryResponse> categories(@RequestParam(required = false) Boolean active) {
        return service.listCategories(active);
    }

    @PostMapping("/downtime-categories") @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('DOWNTIME_MANAGE')")
    DowntimeCategoryResponse createCategory(@Valid @RequestBody DowntimeCategoryCreateRequest req) {
        return service.createCategory(req);
    }

    @PutMapping("/downtime-categories/{id}")
    @PreAuthorize("hasAuthority('DOWNTIME_MANAGE')")
    DowntimeCategoryResponse updateCategory(@PathVariable UUID id, @Valid @RequestBody DowntimeCategoryUpdateRequest req) {
        return service.updateCategory(id, req);
    }

    @GetMapping("/downtime-events")
    @PreAuthorize("hasAuthority('DOWNTIME_VIEW')")
    ResponseEntity<List<DowntimeEventResponse>> listEvents(@RequestParam(required = false) UUID factoryId,
                                                           @RequestParam(required = false) UUID workstationId,
                                                           @RequestParam(required = false) UUID woId,
                                                           @RequestParam(required = false) Boolean openOnly,
                                                           @RequestParam(defaultValue = "0") int page,
                                                           @RequestParam(defaultValue = "50") int size) {
        DowntimePage res = service.listEvents(factoryId, workstationId, woId, openOnly, page, size);
        return ResponseEntity.ok().header("X-Total-Count", String.valueOf(res.totalCount())).body(res.items());
    }

    @PostMapping("/downtime-events/start")
    @PreAuthorize("hasAuthority('DOWNTIME_RECORD')")
    DowntimeEventResponse start(@RequestHeader("Idempotency-Key") UUID key, @Valid @RequestBody StartDowntimeRequest req) {
        return service.start(key, req);
    }

    @PostMapping("/downtime-events/{id}/stop")
    @PreAuthorize("hasAuthority('DOWNTIME_RECORD')")
    DowntimeEventResponse stop(@PathVariable UUID id,
                               @RequestHeader("Idempotency-Key") UUID key,
                               @Valid @RequestBody(required = false) StopDowntimeRequest req) {
        return service.stop(id, key, req);
    }
}
