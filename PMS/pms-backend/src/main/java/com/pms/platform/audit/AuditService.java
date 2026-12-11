package com.pms.platform.audit;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

/** Appends to audit.audit_log inside the caller's transaction (so a rollback removes the entry too). */
@Service
public class AuditService {

    private final JdbcTemplate jdbc;
    private final JsonMapper json;

    public AuditService(JdbcTemplate jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public void record(String action, String entityType, UUID entityId, UUID factoryId, Object before, Object after) {
        jdbc.update("""
                insert into audit.audit_log(actor_id, action, entity_type, entity_id, factory_id, before_state, after_state)
                values (?, ?, ?, ?, ?, ?::jsonb, ?::jsonb)""",
                actor(), action, entityType, entityId, factoryId,
                before == null ? null : json.writeValueAsString(before),
                after == null ? null : json.writeValueAsString(after));
    }

    private UUID actor() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getPrincipal() instanceof AuditablePrincipal p ? p.auditId() : null;
    }
}
