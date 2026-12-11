package com.pms.iam;

import com.pms.platform.scope.ScopeGuard;
import java.util.List;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/roles")
class RoleController {

    private final RoleQuery roles;
    private final ScopeGuard scope;

    RoleController(RoleQuery roles, ScopeGuard scope) {
        this.roles = roles;
        this.scope = scope;
    }

    @GetMapping @PreAuthorize("hasAuthority('STAFF_VIEW')")
    List<RoleResponse> list() {
        if (!scope.orgWide("STAFF_VIEW")) {
            throw new AccessDeniedException("Organization-wide STAFF_VIEW required");
        }
        return roles.roles();
    }
}
