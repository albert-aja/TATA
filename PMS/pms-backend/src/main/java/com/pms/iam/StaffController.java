package com.pms.iam;

import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import java.util.List;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/staff")
class StaffController {

    private final StaffService service;

    StaffController(StaffService service) {
        this.service = service;
    }

    @GetMapping @PreAuthorize("hasAuthority('STAFF_VIEW')")
    List<StaffResponse> list() { return service.list(); }

    @GetMapping("/{id}/grants") @PreAuthorize("hasAuthority('STAFF_VIEW')")
    List<GrantResponse> grants(@PathVariable UUID id) { return service.grantsOf(id); }

    @PostMapping("/{id}/deactivate") @PreAuthorize("hasAuthority('STAFF_MANAGE')")
    StaffResponse deactivate(@PathVariable UUID id) { return service.setActive(id, false); }

    @PostMapping("/{id}/activate") @PreAuthorize("hasAuthority('STAFF_MANAGE')")
    StaffResponse activate(@PathVariable UUID id) { return service.setActive(id, true); }

    @PostMapping @ResponseStatus(HttpStatus.CREATED) @PreAuthorize("hasAuthority('STAFF_MANAGE')")
    StaffResponse create(@Valid @RequestBody StaffRequest req) { return service.create(req); }

    @PostMapping("/{id}/grants") @ResponseStatus(HttpStatus.CREATED) @PreAuthorize("hasAuthority('SCOPE_GRANT')")
    GrantResponse grant(@PathVariable UUID id, @Valid @RequestBody GrantRequest req) { return service.grant(id, req); }

    @DeleteMapping("/{id}/grants/{grantId}") @ResponseStatus(HttpStatus.NO_CONTENT) @PreAuthorize("hasAuthority('SCOPE_GRANT')")
    void revoke(@PathVariable UUID id, @PathVariable UUID grantId) { service.revoke(id, grantId); }
}
