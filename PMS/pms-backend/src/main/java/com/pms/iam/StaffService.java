package com.pms.iam;

import com.pms.platform.audit.AuditService;
import com.pms.platform.audit.AuditablePrincipal;
import com.pms.platform.scope.LocationDirectory;
import com.pms.platform.scope.ScopeGuard;
import com.pms.platform.web.BusinessRuleException;
import com.pms.platform.web.ConflictException;
import com.pms.platform.web.NotFoundException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Staff profiles and grants are organization-wide administration: they need the permission with ORG scope. */
@Service
@Transactional
class StaffService {

    private static final String LAST_ADMIN = "This would remove the last organization-wide administrator";
    private static final Set<String> SCOPE_TYPES = Set.of("ORG", "LEGAL_ENTITY", "FACTORY", "WAREHOUSE");

    private final StaffProfileRepository profiles;
    private final RoleRepository roles;
    private final StaffScopeGrantRepository grants;
    private final LocationDirectory locations;
    private final ScopeGuard scope;
    private final AuditService audit;
    private final ScopeGrantQuery grantQuery;

    StaffService(StaffProfileRepository profiles, RoleRepository roles, StaffScopeGrantRepository grants,
                 LocationDirectory locations, ScopeGuard scope, AuditService audit, ScopeGrantQuery grantQuery) {
        this.profiles = profiles;
        this.roles = roles;
        this.grants = grants;
        this.locations = locations;
        this.scope = scope;
        this.audit = audit;
        this.grantQuery = grantQuery;
    }

    StaffResponse create(StaffRequest req) {
        requireOrgWide("STAFF_MANAGE");
        if (profiles.findByIdentityIssuerAndAuthSubject(req.issuer(), req.subject()).isPresent()) {
            throw new ConflictException("A staff profile already exists for this identity");
        }
        StaffProfile p = new StaffProfile();
        p.setIdentityIssuer(req.issuer());
        p.setAuthSubject(req.subject());
        p.setFullName(req.fullName());
        p.setEmail(req.email());
        p.setEmployeeNo(req.employeeNo());
        p = profiles.saveAndFlush(p);
        audit.record("STAFF_CREATED", "staff_profile", p.getId(), null, null, StaffResponse.of(p));
        return StaffResponse.of(p);
    }

    GrantResponse grant(UUID staffId, GrantRequest req) {
        requireOrgWide("SCOPE_GRANT");
        profiles.findById(staffId).orElseThrow(() -> new NotFoundException("Staff profile not found"));
        Role role = roles.findByCode(req.roleCode()).orElseThrow(() -> new NotFoundException("Role not found: " + req.roleCode()));
        if (!SCOPE_TYPES.contains(req.scopeType())) {
            throw new BusinessRuleException("Invalid scope type: " + req.scopeType());
        }
        boolean org = req.scopeType().equals("ORG");
        if (org && req.scopeId() != null) {
            throw new BusinessRuleException("ORG scope must not carry a scope id");
        }
        if (!org && req.scopeId() == null) {
            throw new BusinessRuleException(req.scopeType() + " scope requires a scope id");
        }
        if (req.validFrom() != null && req.validTo() != null && !req.validTo().isAfter(req.validFrom())) {
            throw new BusinessRuleException("validTo must be after validFrom");
        }
        if (!org && !locations.exists(req.scopeType(), req.scopeId())) {
            throw new NotFoundException(req.scopeType() + " not found");
        }
        StaffScopeGrant g = new StaffScopeGrant();
        g.setStaffProfileId(staffId);
        g.setRoleId(role.getId());
        g.setScopeType(req.scopeType());
        g.setScopeId(req.scopeId());
        g.setValidFrom(req.validFrom());
        g.setValidTo(req.validTo());
        g.setReason(req.reason());
        g = grants.saveAndFlush(g);
        GrantResponse res = new GrantResponse(g.getId(), staffId, role.getCode(), g.getScopeType(), g.getScopeId(),
                locations.name(g.getScopeType(), g.getScopeId()).orElse(null), g.getValidFrom(), g.getValidTo(), null);
        audit.record("GRANT_CREATED", "staff_scope_grant", g.getId(),
                "FACTORY".equals(g.getScopeType()) ? g.getScopeId() : null, null, res);
        return res;
    }

    @Transactional(readOnly = true)
    List<StaffResponse> list() {
        requireOrgWide("STAFF_VIEW");
        return profiles.findAll().stream()
                .sorted(java.util.Comparator.comparing(StaffProfile::getFullName, String.CASE_INSENSITIVE_ORDER))
                .map(StaffResponse::of).toList();
    }

    @Transactional(readOnly = true)
    List<GrantResponse> grantsOf(UUID staffId) {
        requireOrgWide("STAFF_VIEW");
        profiles.findById(staffId).orElseThrow(() -> new NotFoundException("Staff profile not found"));
        Map<UUID, String> roleCodes = new java.util.HashMap<>();
        roles.findAll().forEach(r -> roleCodes.put(r.getId(), r.getCode()));
        return grants.findAllByStaffProfileIdOrderByCreatedAtDesc(staffId).stream()
                .map(g -> new GrantResponse(g.getId(), staffId, roleCodes.get(g.getRoleId()), g.getScopeType(), g.getScopeId(),
                        locations.name(g.getScopeType(), g.getScopeId()).orElse(null), g.getValidFrom(), g.getValidTo(), g.getRevokedAt()))
                .toList();
    }

    StaffResponse setActive(UUID staffId, boolean active) {
        requireOrgWide("STAFF_MANAGE");
        StaffProfile p = profiles.findById(staffId).orElseThrow(() -> new NotFoundException("Staff profile not found"));
        if (!active && staffId.equals(currentStaffId())) {
            throw new BusinessRuleException("You cannot deactivate your own profile");
        }
        if (!active && grantQuery.holdsOrgAdminGrant(staffId) && grantQuery.countOrgAdmins(staffId, null) == 0) {
            throw new BusinessRuleException(LAST_ADMIN);
        }
        StaffStatus target = active ? StaffStatus.ACTIVE : StaffStatus.INACTIVE;
        if (p.getStatus() != target) {
            p.setStatus(target);
            p = profiles.saveAndFlush(p);
            audit.record(active ? "STAFF_ACTIVATED" : "STAFF_DEACTIVATED", "staff_profile", p.getId(), null, null, StaffResponse.of(p));
        }
        return StaffResponse.of(p);
    }

    private UUID currentStaffId() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getPrincipal() instanceof AuditablePrincipal a ? a.auditId() : null;
    }

    void revoke(UUID staffId, UUID grantId) {
        requireOrgWide("SCOPE_GRANT");
        StaffScopeGrant g = grants.findById(grantId)
                .filter(x -> x.getStaffProfileId().equals(staffId))
                .orElseThrow(() -> new NotFoundException("Grant not found"));
        if (g.getRevokedAt() != null) {
            return;
        }
        if (grantQuery.isEffectiveOrgAdminGrant(grantId) && grantQuery.countOrgAdmins(null, grantId) == 0) {
            throw new BusinessRuleException(LAST_ADMIN);
        }
        g.setRevokedAt(Instant.now());
        grants.saveAndFlush(g);
        audit.record("GRANT_REVOKED", "staff_scope_grant", g.getId(), null, null, Map.of("staffProfileId", staffId.toString()));
    }

    private void requireOrgWide(String permission) {
        if (!scope.orgWide(permission)) {
            throw new AccessDeniedException("Organization-wide " + permission + " required");
        }
    }
}
