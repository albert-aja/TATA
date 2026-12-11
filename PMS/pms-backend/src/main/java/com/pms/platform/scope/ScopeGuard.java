package com.pms.platform.scope;

import com.pms.platform.identity.PmsPrincipal;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/** Used from {@code @PreAuthorize("@scope.can('ORG_VIEW', #factoryId)")}. */
@Component("scope")
public class ScopeGuard {

    public boolean can(String permission, UUID factoryId) {
        return current().can(permission, factoryId);
    }

    public boolean canWarehouse(String permission, UUID factoryId, UUID warehouseId) {
        return current().canWarehouse(permission, factoryId, warehouseId);
    }

    public boolean orgWide(String permission) {
        return current().isOrgWide(permission);
    }

    public ScopeContext current() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof PmsPrincipal p) {
            return p.scope();
        }
        return ScopeContext.empty();
    }
}
