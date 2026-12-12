package com.pms.iam;

import com.pms.platform.scope.RecipientDirectory;
import com.pms.platform.scope.ScopeCatalog;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Resolves effective notification recipients from {@code iam.staff_scope_grant} and {@link ScopeCatalog}. */
@Service
@Transactional(readOnly = true)
class IamRecipientDirectory implements RecipientDirectory {

    private final JdbcTemplate jdbc;
    private final ScopeCatalog catalog;

    IamRecipientDirectory(JdbcTemplate jdbc, ScopeCatalog catalog) {
        this.jdbc = jdbc;
        this.catalog = catalog;
    }

    @Override
    public Set<UUID> recipientsForFactoryPermission(String permission, UUID factoryId, UUID excludeUserId) {
        if (factoryId == null) return recipientsForOrgWidePermission(permission, excludeUserId);
        List<GrantRow> rows = effectiveGrants(permission);
        Set<UUID> out = new LinkedHashSet<>();
        for (GrantRow r : rows) {
            if (excludeUserId != null && excludeUserId.equals(r.staffId())) continue;
            boolean matches = switch (r.scopeType()) {
                case "ORG" -> true;
                case "LEGAL_ENTITY" -> catalog.factoriesOfLegalEntity(r.scopeId()).contains(factoryId);
                case "FACTORY" -> factoryId.equals(r.scopeId());
                case "WAREHOUSE" -> catalog.factoryOfWarehouse(r.scopeId()).map(factoryId::equals).orElse(false);
                default -> false;
            };
            if (matches) out.add(r.staffId());
        }
        return out;
    }

    @Override
    public Set<UUID> recipientsForOrgWidePermission(String permission, UUID excludeUserId) {
        List<GrantRow> rows = effectiveGrants(permission);
        Set<UUID> out = new LinkedHashSet<>();
        for (GrantRow r : rows) {
            if (excludeUserId != null && excludeUserId.equals(r.staffId())) continue;
            if ("ORG".equals(r.scopeType())) {
                out.add(r.staffId());
            }
        }
        return out;
    }

    private List<GrantRow> effectiveGrants(String permission) {
        return jdbc.query("""
                select distinct p.id staff_id, g.scope_type, g.scope_id
                  from iam.staff_scope_grant g
                  join iam.staff_profile p on p.id = g.staff_profile_id
                  join iam.role_permission rp on rp.role_id = g.role_id
                 where p.status = 'ACTIVE'
                   and g.revoked_at is null
                   and (g.valid_from is null or g.valid_from <= now())
                   and (g.valid_to is null or g.valid_to > now())
                   and rp.permission_code = ?""",
                (rs, n) -> new GrantRow(
                        rs.getObject("staff_id", UUID.class),
                        rs.getString("scope_type"),
                        rs.getObject("scope_id", UUID.class)),
                permission);
    }

    private record GrantRow(UUID staffId, String scopeType, UUID scopeId) { }
}
