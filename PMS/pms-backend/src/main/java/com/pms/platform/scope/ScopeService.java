package com.pms.platform.scope;

import com.pms.iam.ScopeGrantQuery;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class ScopeService {

    private final ScopeGrantQuery grants;
    private final ScopeCatalog catalog;

    public ScopeService(ScopeGrantQuery grants, ScopeCatalog catalog) {
        this.grants = grants;
        this.catalog = catalog;
    }

    /** Context from effective grants only (not revoked, inside validity window). */
    public ScopeContext contextFor(UUID staffProfileId) {
        return ScopeContext.of(grants.activeGrantsFor(staffProfileId), catalog);
    }
}
