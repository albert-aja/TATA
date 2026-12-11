package com.pms.platform.audit;

import java.util.UUID;

/** Implemented by the authenticated principal so JPA auditing can stamp created_by/updated_by. */
public interface AuditablePrincipal {
    UUID auditId();
}
