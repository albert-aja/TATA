package com.pms.platform.identity;

import com.pms.platform.audit.AuditablePrincipal;
import com.pms.platform.scope.ScopeContext;
import java.util.Set;
import java.util.UUID;

public record PmsPrincipal(UUID staffProfileId, String issuer, String subject,
                           Set<String> permissions, ScopeContext scope) implements AuditablePrincipal {
    @Override
    public UUID auditId() {
        return staffProfileId;
    }
}
