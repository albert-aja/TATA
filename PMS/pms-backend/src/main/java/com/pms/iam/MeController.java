package com.pms.iam;

import com.pms.platform.identity.PmsPrincipal;
import com.pms.platform.scope.LocationDirectory;
import com.pms.platform.web.NotFoundException;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** "Who am I and what may I do" for the web client. Reflects effective grants only. */
@RestController
@RequestMapping("/api/v1/me")
class MeController {

    private final StaffProfileRepository profiles;
    private final ScopeGrantQuery grantQuery;
    private final LocationDirectory locations;

    MeController(StaffProfileRepository profiles, ScopeGrantQuery grantQuery, LocationDirectory locations) {
        this.profiles = profiles;
        this.grantQuery = grantQuery;
        this.locations = locations;
    }

    @GetMapping
    MeResponse me(@AuthenticationPrincipal PmsPrincipal principal) {
        StaffProfile p = profiles.findById(principal.staffProfileId()).orElseThrow(() -> new NotFoundException("Profile not found"));
        List<MeGrant> grants = grantQuery.effectiveGrantsOf(p.getId()).stream()
                .map(g -> new MeGrant(g.roleCode(), g.scopeType(), g.scopeId(), locations.name(g.scopeType(), g.scopeId()).orElse(null)))
                .toList();
        return new MeResponse(p.getId(), p.getFullName(), p.getEmail(), principal.permissions(),
                principal.scope().orgWidePermissions(), grants);
    }
}
