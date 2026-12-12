package com.pms.routing;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/routings")
class RoutingController {

    private final RoutingService service;

    RoutingController(RoutingService service) {
        this.service = service;
    }

    @GetMapping @PreAuthorize("hasAuthority('ROUTING_VIEW')")
    List<RoutingSummary> list(@RequestParam(required = false) String q, @RequestParam(required = false) UUID itemId) { return service.list(q, itemId); }

    @GetMapping("/workstations") @PreAuthorize("hasAuthority('ROUTING_VIEW')")
    List<WorkstationResponse> workstations(@RequestParam UUID factoryId) { return service.workstations(factoryId); }

    @GetMapping("/{id}") @PreAuthorize("hasAuthority('ROUTING_VIEW')")
    RoutingResponse get(@PathVariable UUID id) { return service.get(id); }

    @GetMapping("/{id}/versions/{no}") @PreAuthorize("hasAuthority('ROUTING_VIEW')")
    RoutingVersionResponse version(@PathVariable UUID id, @PathVariable int no) { return service.version(id, no); }

    @PostMapping @ResponseStatus(HttpStatus.CREATED) @PreAuthorize("hasAuthority('ROUTING_MANAGE')")
    RoutingVersionResponse create(@Valid @RequestBody CreateRoutingRequest req) { return service.create(req); }

    @PostMapping("/{id}/versions") @ResponseStatus(HttpStatus.CREATED) @PreAuthorize("hasAuthority('ROUTING_MANAGE')")
    RoutingVersionResponse newVersion(@PathVariable UUID id) { return service.newVersion(id); }

    @PutMapping("/{id}/versions/{no}") @PreAuthorize("hasAuthority('ROUTING_MANAGE')")
    RoutingVersionResponse update(@PathVariable UUID id, @PathVariable int no, @Valid @RequestBody RoutingVersionRequest req) { return service.update(id, no, req); }

    @DeleteMapping("/{id}/versions/{no}") @ResponseStatus(HttpStatus.NO_CONTENT) @PreAuthorize("hasAuthority('ROUTING_MANAGE')")
    void discard(@PathVariable UUID id, @PathVariable int no) { service.discard(id, no); }

    @PostMapping("/{id}/versions/{no}/submit") @PreAuthorize("hasAuthority('ROUTING_MANAGE')")
    RoutingVersionResponse submit(@PathVariable UUID id, @PathVariable int no) { return service.submit(id, no); }

    @PostMapping("/{id}/versions/{no}/approve") @PreAuthorize("hasAuthority('ROUTING_APPROVE')")
    RoutingVersionResponse approve(@PathVariable UUID id, @PathVariable int no, @Valid @RequestBody(required = false) NoteRequest req) {
        return service.approve(id, no, req == null ? null : req.note());
    }

    @PostMapping("/{id}/versions/{no}/reject") @PreAuthorize("hasAuthority('ROUTING_APPROVE')")
    RoutingVersionResponse reject(@PathVariable UUID id, @PathVariable int no, @Valid @RequestBody RejectNoteRequest req) { return service.reject(id, no, req.note()); }

    @PostMapping("/{id}/versions/{no}/retire") @PreAuthorize("hasAuthority('ROUTING_APPROVE')")
    RoutingVersionResponse retire(@PathVariable UUID id, @PathVariable int no, @Valid @RequestBody(required = false) NoteRequest req) {
        return service.retire(id, no, req == null ? null : req.note());
    }

    @PutMapping("/{id}/versions/{no}/operations/{seq}/assignments/{factoryId}") @PreAuthorize("hasAuthority('ROUTING_ASSIGN')")
    RoutingVersionResponse assign(@PathVariable UUID id, @PathVariable int no, @PathVariable int seq, @PathVariable UUID factoryId, @Valid @RequestBody AssignmentRequest req) {
        return service.assign(id, no, seq, factoryId, req.workstationId());
    }

    @DeleteMapping("/{id}/versions/{no}/operations/{seq}/assignments/{factoryId}") @PreAuthorize("hasAuthority('ROUTING_ASSIGN')")
    RoutingVersionResponse unassign(@PathVariable UUID id, @PathVariable int no, @PathVariable int seq, @PathVariable UUID factoryId) {
        return service.unassign(id, no, seq, factoryId);
    }
}
