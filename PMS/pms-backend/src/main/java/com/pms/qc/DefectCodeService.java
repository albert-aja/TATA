package com.pms.qc;

import com.pms.platform.audit.AuditService;
import com.pms.platform.audit.AuditablePrincipal;
import com.pms.platform.scope.ScopeGuard;
import com.pms.platform.web.BusinessRuleException;
import com.pms.platform.web.ConflictException;
import com.pms.platform.web.NotFoundException;
import com.pms.qc.QcDtos.DefectCodeCreateRequest;
import com.pms.qc.QcDtos.DefectCodeResponse;
import com.pms.qc.QcDtos.DefectCodeUpdateRequest;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
class DefectCodeService {

    private final JdbcTemplate jdbc;
    private final ScopeGuard scope;
    private final AuditService audit;

    DefectCodeService(JdbcTemplate jdbc, ScopeGuard scope, AuditService audit) {
        this.jdbc = jdbc;
        this.scope = scope;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    List<DefectCodeResponse> list(Boolean active) {
        if (active != null) {
            return jdbc.query(
                    "select id, code, name, category, default_severity, active from qc.defect_code where active = ? order by code",
                    (rs, n) -> map(rs), active);
        }
        return jdbc.query(
                "select id, code, name, category, default_severity, active from qc.defect_code order by code",
                (rs, n) -> map(rs));
    }

    DefectCodeResponse create(DefectCodeCreateRequest req) {
        requireOrgManage();
        String code = req.code().trim().toUpperCase(Locale.ROOT);
        String severity = normalizeSeverity(req.defaultSeverity());
        String category = req.category().trim().toUpperCase(Locale.ROOT);
        UUID id = UUID.randomUUID();
        UUID me = currentStaff();
        try {
            jdbc.update("""
                    insert into qc.defect_code(id, created_by, updated_by, code, name, category, default_severity, active)
                    values (?, ?, ?, ?, ?, ?, ?, true)""",
                    id, me, me, code, req.name().trim(), category, severity);
        } catch (DuplicateKeyException e) {
            throw new ConflictException("Defect code " + code + " already exists");
        }
        DefectCodeResponse created = findById(id);
        audit.record("QC_DEFECT_CODE_CREATED", "defect_code", id, null, null, created);
        return created;
    }

    DefectCodeResponse update(UUID id, DefectCodeUpdateRequest req) {
        requireOrgManage();
        DefectCodeResponse before = findById(id);
        String severity = normalizeSeverity(req.defaultSeverity());
        String category = req.category().trim().toUpperCase(Locale.ROOT);
        UUID me = currentStaff();
        jdbc.update("""
                update qc.defect_code
                   set name = ?, category = ?, default_severity = ?, active = ?, updated_by = ?, updated_at = now(), version = version + 1
                 where id = ?""",
                req.name().trim(), category, severity, req.active(), me, id);
        DefectCodeResponse after = findById(id);
        audit.record("QC_DEFECT_CODE_UPDATED", "defect_code", id, null, before, after);
        return after;
    }

    @Transactional(readOnly = true)
    DefectCodeResponse findById(UUID id) {
        return jdbc.query(
                "select id, code, name, category, default_severity, active from qc.defect_code where id = ?",
                (rs, n) -> map(rs), id).stream().findFirst()
                .orElseThrow(() -> new NotFoundException("Defect code not found"));
    }

    private void requireOrgManage() {
        if (!scope.current().isOrgWide("QC_PLAN_MANAGE")) {
            throw new AccessDeniedException("Organization-wide QC_PLAN_MANAGE is required");
        }
    }

    private static String normalizeSeverity(String raw) {
        String s = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
        if (!QcValidation.SEVERITIES.contains(s)) {
            throw new BusinessRuleException("Severity must be MINOR, MAJOR, or CRITICAL");
        }
        return s;
    }

    private static DefectCodeResponse map(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new DefectCodeResponse(
                rs.getObject("id", UUID.class),
                rs.getString("code"),
                rs.getString("name"),
                rs.getString("category"),
                rs.getString("default_severity"),
                rs.getBoolean("active"));
    }

    private static UUID currentStaff() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof AuditablePrincipal p) {
            return p.auditId();
        }
        throw new AccessDeniedException("Not authenticated");
    }
}
