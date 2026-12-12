package com.pms.org;

import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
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

/** Shift definitions, calendars, workstation-shift schedules, and scoped workstation lookup. */
@RestController
@RequestMapping("/api/v1")
class ShiftController {

    private final ShiftService service;

    ShiftController(ShiftService service) {
        this.service = service;
    }

    @GetMapping("/workstations")
    @PreAuthorize("hasAnyAuthority('ORG_VIEW','SHIFT_VIEW','DOWNTIME_VIEW','WO_VIEW')")
    List<WorkstationSummary> workstations(@RequestParam(required = false) UUID factoryId,
                                          @RequestParam(required = false) Boolean active) {
        return service.listWorkstations(factoryId, active);
    }

    @GetMapping("/shifts")
    @PreAuthorize("hasAuthority('SHIFT_VIEW')")
    ResponseEntity<List<ShiftResponse>> listShifts(@RequestParam(required = false) UUID factoryId,
                                                   @RequestParam(required = false) Boolean active,
                                                   @RequestParam(defaultValue = "0") int page,
                                                   @RequestParam(defaultValue = "50") int size) {
        PagedItems<ShiftResponse> res = service.listShifts(factoryId, active, page, size);
        return ResponseEntity.ok().header("X-Total-Count", String.valueOf(res.totalCount())).body(res.items());
    }

    @PostMapping("/shifts") @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('SHIFT_MANAGE')")
    ShiftResponse createShift(@Valid @RequestBody ShiftCreateRequest req) {
        return service.createShift(req);
    }

    @PutMapping("/shifts/{id}")
    @PreAuthorize("hasAuthority('SHIFT_MANAGE')")
    ShiftResponse updateShift(@PathVariable UUID id, @Valid @RequestBody ShiftUpdateRequest req) {
        return service.updateShift(id, req);
    }

    @GetMapping("/shift-calendar")
    @PreAuthorize("hasAuthority('SHIFT_VIEW')")
    ResponseEntity<List<ShiftCalendarResponse>> listCalendar(
            @RequestParam(required = false) UUID factoryId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        PagedItems<ShiftCalendarResponse> res = service.listCalendar(factoryId, from, to, page, size);
        return ResponseEntity.ok().header("X-Total-Count", String.valueOf(res.totalCount())).body(res.items());
    }

    @PutMapping("/shift-calendar")
    @PreAuthorize("hasAuthority('SHIFT_MANAGE')")
    ShiftCalendarResponse upsertCalendar(@Valid @RequestBody ShiftCalendarRequest req) {
        return service.upsertCalendar(req);
    }

    @GetMapping("/workstation-shifts")
    @PreAuthorize("hasAuthority('SHIFT_VIEW')")
    ResponseEntity<List<WorkstationShiftResponse>> listWorkstationShifts(
            @RequestParam(required = false) UUID factoryId,
            @RequestParam(required = false) UUID workstationId,
            @RequestParam(required = false) Boolean active,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        PagedItems<WorkstationShiftResponse> res = service.listWorkstationShifts(factoryId, workstationId, active, page, size);
        return ResponseEntity.ok().header("X-Total-Count", String.valueOf(res.totalCount())).body(res.items());
    }

    @PostMapping("/workstation-shifts") @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('SHIFT_MANAGE')")
    WorkstationShiftResponse assignWorkstationShift(@Valid @RequestBody WorkstationShiftRequest req) {
        return service.assignWorkstationShift(req);
    }

    @PostMapping("/workstation-shifts/{id}/deactivate")
    @PreAuthorize("hasAuthority('SHIFT_MANAGE')")
    WorkstationShiftResponse deactivateWorkstationShift(@PathVariable UUID id) {
        return service.deactivateWorkstationShift(id);
    }
}
