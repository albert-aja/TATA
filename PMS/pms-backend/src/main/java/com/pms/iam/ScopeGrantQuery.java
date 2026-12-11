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

    private static final String EFFECTIVE =
            " g.revoked_at is null and (g.valid_from is null or g.valid_from <= now()) and (g.valid_to is null or g.valid_to > now()) ";

    /** Distinct ACTIVE profiles holding an effective ORG-scope grant with SCOPE_GRANT, ignoring one profile and/or one grant. */
    public long countOrgAdmins(UUID excludeProfileId, UUID excludeGrantId) {
        Long n = jdbc.queryForObject("""
                select count(distinct p.id)
                  from iam.staff_scope_grant g
                  join iam.staff_profile p on p.id = g.staff_profile_id and p.status = 'ACTIVE'
                  join iam.role_permission rp on rp.role_id = g.role_id and rp.permission_code = 'SCOPE_GRANT'
                 where g.scope_type = 'ORG' and """ + EFFECTIVE + """
                   and (?::uuid is null or p.id <> ?::uuid) and (?::uuid is null or g.id <> ?::uuid)""",
                Long.class, excludeProfileId, excludeProfileId, excludeGrantId, excludeGrantId);
        return n == null ? 0 : n;
    }

    /** True when this grant is an effective organization-wide administrator grant. */
    public boolean isEffectiveOrgAdminGrant(UUID grantId) {
        Integer n = jdbc.queryForObject("""
                select count(*) from iam.staff_scope_grant g
                  join iam.role_permission rp on rp.role_id = g.role_id and rp.permission_code = 'SCOPE_GRANT'
                 where g.id = ? and g.scope_type = 'ORG' and """ + EFFECTIVE, Integer.class, grantId);
        return n != null && n > 0;
    }

    /** True when the profile currently holds at least one effective organization-wide administrator grant. */
    public boolean holdsOrgAdminGrant(UUID staffProfileId) {
        Integer n = jdbc.queryForObject("""
                select count(*) from iam.staff_scope_grant g
                  join iam.role_permission rp on rp.role_id = g.role_id and rp.permission_code = 'SCOPE_GRANT'
                 where g.staff_profile_id = ? and g.scope_type = 'ORG' and """ + EFFECTIVE, Integer.class, staffProfileId);
        return n != null && n > 0;
    }

    public record EffectiveGrant(String roleCode, String scopeType, UUID scopeId) { }

    public List<ScopeGrantView> activeGrantsFor(UUID staffProfileId) {
        return jdbc.query(SQL, (rs, i) -> new ScopeGrantView(
                rs.getString("permission_code"), rs.getString("scope_type"), rs.getObject("scope_id", UUID.class)),
                staffProfileId);
    }
}
