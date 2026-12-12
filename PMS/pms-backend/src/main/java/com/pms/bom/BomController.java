package com.pms.bom;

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
@RequestMapping("/api/v1/boms")
class BomController {

    private final BomService service;

    BomController(BomService service) {
        this.service = service;
    }

    @GetMapping @PreAuthorize("hasAuthority('BOM_VIEW')")
    List<BomSummary> list(@RequestParam(required = false) String q, @RequestParam(required = false) UUID itemId) { return service.list(q, itemId); }

    @GetMapping("/{id}") @PreAuthorize("hasAuthority('BOM_VIEW')")
    BomResponse get(@PathVariable UUID id) { return service.get(id); }

    @GetMapping("/{id}/versions/{no}") @PreAuthorize("hasAuthority('BOM_VIEW')")
    BomVersionResponse version(@PathVariable UUID id, @PathVariable int no) { return service.version(id, no); }

    @GetMapping("/{id}/diff") @PreAuthorize("hasAuthority('BOM_VIEW')")
    BomDiffResponse diff(@PathVariable UUID id, @RequestParam int from, @RequestParam int to) { return service.diff(id, from, to); }

    @PostMapping @ResponseStatus(HttpStatus.CREATED) @PreAuthorize("hasAuthority('BOM_MANAGE')")
    BomVersionResponse create(@Valid @RequestBody CreateBomRequest req) { return service.create(req); }

    @PostMapping("/{id}/versions") @ResponseStatus(HttpStatus.CREATED) @PreAuthorize("hasAuthority('BOM_MANAGE')")
    BomVersionResponse newVersion(@PathVariable UUID id) { return service.newVersion(id); }

    @PutMapping("/{id}/versions/{no}") @PreAuthorize("hasAuthority('BOM_MANAGE')")
    BomVersionResponse update(@PathVariable UUID id, @PathVariable int no, @Valid @RequestBody BomVersionRequest req) { return service.update(id, no, req); }

    @DeleteMapping("/{id}/versions/{no}") @ResponseStatus(HttpStatus.NO_CONTENT) @PreAuthorize("hasAuthority('BOM_MANAGE')")
    void discard(@PathVariable UUID id, @PathVariable int no) { service.discard(id, no); }

    @PostMapping("/{id}/versions/{no}/submit") @PreAuthorize("hasAuthority('BOM_MANAGE')")
    BomVersionResponse submit(@PathVariable UUID id, @PathVariable int no) { return service.submit(id, no); }

    @PostMapping("/{id}/versions/{no}/approve") @PreAuthorize("hasAuthority('BOM_APPROVE')")
    BomVersionResponse approve(@PathVariable UUID id, @PathVariable int no, @Valid @RequestBody(required = false) NoteRequest req) {
        return service.approve(id, no, req == null ? null : req.note());
    }

    @PostMapping("/{id}/versions/{no}/reject") @PreAuthorize("hasAuthority('BOM_APPROVE')")
    BomVersionResponse reject(@PathVariable UUID id, @PathVariable int no, @Valid @RequestBody RejectNoteRequest req) { return service.reject(id, no, req.note()); }

    @PostMapping("/{id}/versions/{no}/retire") @PreAuthorize("hasAuthority('BOM_APPROVE')")
    BomVersionResponse retire(@PathVariable UUID id, @PathVariable int no, @Valid @RequestBody(required = false) NoteRequest req) {
        return service.retire(id, no, req == null ? null : req.note());
    }
}
