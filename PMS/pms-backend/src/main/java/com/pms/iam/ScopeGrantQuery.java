package com.pms.iam;

import com.pms.platform.scope.ScopeGrantView;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Reads the grants that are currently effective: not revoked and inside their validity window. */
@Repository
public class ScopeGrantQuery {

    private static final String SQL = """
            select rp.permission_code, g.scope_type, g.scope_id
              from iam.staff_scope_grant g
              join iam.role_permission rp on rp.role_id = g.role_id
             where g.staff_profile_id = ?
               and g.revoked_at is null
               and (g.valid_from is null or g.valid_from <= now())
               and (g.valid_to is null or g.valid_to > now())
            """;

    private final JdbcTemplate jdbc;

    public ScopeGrantQuery(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Effective grants with their role code, for the "my access" view. */
    public List<EffectiveGrant> effectiveGrantsOf(UUID staffProfileId) {
        return jdbc.query("""
                select r.code as role_code, g.scope_type, g.scope_id
                  from iam.staff_scope_grant g join iam.role r on r.id = g.role_id
                 where g.staff_profile_id = ? and g.revoked_at is null
                   and (g.valid_from is null or g.valid_from <= now())
                   and (g.valid_to is null or g.valid_to > now())
                 order by g.created_at""",
                (rs, i) -> new EffectiveGrant(rs.getString("role_code"), rs.getString("scope_type"), rs.getObject("scope_id", UUID.class)),
                staffProfileId);
    }

    public record EffectiveGrant(String roleCode, String scopeType, UUID scopeId) { }

    public List<ScopeGrantView> activeGrantsFor(UUID staffProfileId) {
        return jdbc.query(SQL, (rs, i) -> new ScopeGrantView(
                rs.getString("permission_code"), rs.getString("scope_type"), rs.getObject("scope_id", UUID.class)),
                staffProfileId);
    }
}
