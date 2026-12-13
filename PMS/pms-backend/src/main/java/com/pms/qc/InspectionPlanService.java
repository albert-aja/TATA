package com.pms.qc;

import com.pms.item.ItemInfo;
import com.pms.item.ItemQuery;
import com.pms.item.ItemQuery.CategoryInfo;
import com.pms.platform.audit.AuditService;
import com.pms.platform.audit.AuditablePrincipal;
import com.pms.platform.scope.ScopeGuard;
import com.pms.platform.web.BusinessRuleException;
import com.pms.platform.web.ConflictException;
import com.pms.platform.web.NotFoundException;
import com.pms.qc.QcDtos.ChecklistItemRequest;
import com.pms.qc.QcDtos.ChecklistItemResponse;
import com.pms.qc.QcDtos.InspectionPlanCreateRequest;
import com.pms.qc.QcDtos.InspectionPlanDetail;
import com.pms.qc.QcDtos.InspectionPlanSummary;
import com.pms.qc.QcDtos.InspectionPlanUpdateRequest;
import com.pms.qc.QcDtos.QcPage;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Service
@Transactional
class InspectionPlanService {

    record ActivePlan(UUID id, String code, int planVersion, String appliesTo, UUID itemId, UUID categoryId) { }

    private final JdbcTemplate jdbc;
    private final ItemQuery items;
    private final ScopeGuard scope;
    private final AuditService audit;
    private final JsonMapper json;

    InspectionPlanService(JdbcTemplate jdbc, ItemQuery items, ScopeGuard scope, AuditService audit, JsonMapper json) {
        this.jdbc = jdbc;
        this.items = items;
        this.scope = scope;
        this.audit = audit;
        this.json = json;
    }

    @Transactional(readOnly = true)
    QcPage<InspectionPlanSummary> list(String appliesTo, String status, UUID itemId, int page, int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(size, 200));

        StringBuilder where = new StringBuilder(" where 1 = 1");
        List<Object> args = new ArrayList<>();
        if (appliesTo != null && !appliesTo.isBlank()) {
            where.append(" and p.applies_to = ?");
            args.add(normalizeAppliesTo(appliesTo));
        }
        if (status != null && !status.isBlank()) {
            where.append(" and p.status = ?");
            args.add(status.trim().toUpperCase(Locale.ROOT));
        }
        if (itemId != null) {
            where.append(" and p.item_id = ?");
            args.add(itemId);
        }

        Long total = jdbc.queryForObject("select count(*) from qc.inspection_plan p" + where, Long.class, args.toArray());
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(safeSize);
        pageArgs.add(safePage * safeSize);

        List<PlanRow> rows = jdbc.query("""
                select p.id, p.code, p.name, p.applies_to, p.item_id, p.category_id,
                       p.plan_version, p.status, p.updated_at,
                       (select count(*) from qc.checklist_item c where c.plan_id = p.id) as item_count
                  from qc.inspection_plan p""" + where + " order by p.updated_at desc, p.code asc limit ? offset ?",
                (rs, n) -> new PlanRow(
                        rs.getObject("id", UUID.class),
                        rs.getString("code"),
                        rs.getString("name"),
                        rs.getString("applies_to"),
                        rs.getObject("item_id", UUID.class),
                        rs.getObject("category_id", UUID.class),
                        rs.getInt("plan_version"),
                        rs.getString("status"),
                        rs.getInt("item_count"),
                        rs.getTimestamp("updated_at").toInstant()),
                pageArgs.toArray());

        Map<UUID, ItemInfo> itemCache = new HashMap<>();
        Map<UUID, CategoryInfo> catCache = new HashMap<>();
        List<InspectionPlanSummary> summaries = rows.stream().map(r -> {
            String itemCode = r.itemId() == null ? null : itemCache.computeIfAbsent(r.itemId(), id -> items.find(id).orElse(null)) == null
                    ? null : itemCache.get(r.itemId()).code();
            String catCode = r.categoryId() == null ? null : catCache.computeIfAbsent(r.categoryId(), id -> items.findCategory(id).orElse(null)) == null
                    ? null : catCache.get(r.categoryId()).code();
            return new InspectionPlanSummary(r.id(), r.code(), r.name(), r.appliesTo(), r.itemId(), itemCode,
                    r.categoryId(), catCode, r.planVersion(), r.status(), r.itemCount(), r.updatedAt());
        }).toList();
        return new QcPage<>(summaries, total == null ? 0L : total);
    }

    @Transactional(readOnly = true)
    InspectionPlanDetail get(UUID id) {
        return loadDetail(id);
    }

    InspectionPlanDetail create(InspectionPlanCreateRequest req) {
        requireOrgManage();
        if (req.itemId() == null && req.categoryId() == null) {
            throw new BusinessRuleException("Either itemId or categoryId is required for an inspection plan");
        }
        String appliesTo = normalizeAppliesTo(req.appliesTo());
        if (req.itemId() != null) {
            items.find(req.itemId()).orElseThrow(() -> new BusinessRuleException("Item not found"));
        }
        if (req.categoryId() != null) {
            items.findCategory(req.categoryId()).orElseThrow(() -> new BusinessRuleException("Category not found"));
        }
        validateChecklist(req.checklistItems());

        String code = req.code().trim().toUpperCase(Locale.ROOT);
        UUID id = UUID.randomUUID();
        UUID me = currentStaff();
        try {
            jdbc.update("""
                    insert into qc.inspection_plan(id, created_by, updated_by, code, name, applies_to, item_id, category_id,
                        sampling_rule, plan_version, status, description)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, 1, 'DRAFT', ?)""",
                    id, me, me, code, req.name().trim(), appliesTo, req.itemId(), req.categoryId(),
                    toJson(req.samplingRule()), blankToNull(req.description()));
        } catch (DuplicateKeyException e) {
            throw new ConflictException("Inspection plan " + code + " v1 already exists");
        }
        insertChecklist(id, req.checklistItems());
        InspectionPlanDetail detail = loadDetail(id);
        audit.record("QC_PLAN_CREATED", "inspection_plan", id, null, null, detail);
        return detail;
    }

    InspectionPlanDetail update(UUID id, InspectionPlanUpdateRequest req) {
        requireOrgManage();
        InspectionPlanDetail before = lockAndLoad(id);
        if (!"DRAFT".equals(before.status())) {
            throw new ConflictException("Only DRAFT inspection plans can be edited; create a new version instead");
        }
        validateChecklist(req.checklistItems());
        UUID me = currentStaff();
        jdbc.update("""
                update qc.inspection_plan
                   set name = ?, sampling_rule = ?::jsonb, description = ?, updated_by = ?, updated_at = now(), version = version + 1
                 where id = ?""",
                req.name().trim(), toJson(req.samplingRule()), blankToNull(req.description()), me, id);
        jdbc.update("delete from qc.checklist_item where plan_id = ?", id);
        insertChecklist(id, req.checklistItems());
        InspectionPlanDetail after = loadDetail(id);
        audit.record("QC_PLAN_UPDATED", "inspection_plan", id, null, before, after);
        return after;
    }

    InspectionPlanDetail activate(UUID id) {
        requireOrgManage();
        InspectionPlanDetail before = lockAndLoad(id);
        if (!"DRAFT".equals(before.status())) {
            throw new ConflictException("Only a DRAFT inspection plan can be activated (current: " + before.status() + ")");
        }
        if (before.checklistItems().isEmpty()) {
            throw new BusinessRuleException("An inspection plan must have at least one checklist item before activation");
        }
        UUID me = currentStaff();
        if (before.itemId() != null) {
            jdbc.update("""
                    update qc.inspection_plan
                       set status = 'ARCHIVED', updated_by = ?, updated_at = now(), version = version + 1
                     where applies_to = ? and item_id = ? and status = 'ACTIVE' and id <> ?""",
                    me, before.appliesTo(), before.itemId(), id);
        } else if (before.categoryId() != null) {
            jdbc.update("""
                    update qc.inspection_plan
                       set status = 'ARCHIVED', updated_by = ?, updated_at = now(), version = version + 1
                     where applies_to = ? and item_id is null and category_id = ? and status = 'ACTIVE' and id <> ?""",
                    me, before.appliesTo(), before.categoryId(), id);
        }
        jdbc.update("""
                update qc.inspection_plan
                   set status = 'ACTIVE', updated_by = ?, updated_at = now(), version = version + 1
                 where id = ?""", me, id);
        InspectionPlanDetail after = loadDetail(id);
        audit.record("QC_PLAN_ACTIVATED", "inspection_plan", id, null, before, after);
        return after;
    }

    InspectionPlanDetail archive(UUID id) {
        requireOrgManage();
        InspectionPlanDetail before = lockAndLoad(id);
        if ("ARCHIVED".equals(before.status())) {
            return before;
        }
        UUID me = currentStaff();
        jdbc.update("""
                update qc.inspection_plan
                   set status = 'ARCHIVED', updated_by = ?, updated_at = now(), version = version + 1
                 where id = ?""", me, id);
        InspectionPlanDetail after = loadDetail(id);
        audit.record("QC_PLAN_ARCHIVED", "inspection_plan", id, null, before, after);
        return after;
    }

    InspectionPlanDetail newVersion(UUID id) {
        requireOrgManage();
        InspectionPlanDetail source = lockAndLoad(id);
        Integer maxVer = jdbc.queryForObject(
                "select max(plan_version) from qc.inspection_plan where code = ?", Integer.class, source.code());
        int nextVer = (maxVer == null ? source.planVersion() : maxVer) + 1;
        UUID newId = UUID.randomUUID();
        UUID me = currentStaff();
        jdbc.update("""
                insert into qc.inspection_plan(id, created_by, updated_by, code, name, applies_to, item_id, category_id,
                    sampling_rule, plan_version, status, description)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?, 'DRAFT', ?)""",
                newId, me, me, source.code(), source.name(), source.appliesTo(), source.itemId(), source.categoryId(),
                toJson(source.samplingRule()), nextVer, source.description());
        for (ChecklistItemResponse c : source.checklistItems()) {
            jdbc.update("""
                    insert into qc.checklist_item(id, plan_id, seq, description, check_type, spec_min, spec_max, uom, critical, required)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                    UUID.randomUUID(), newId, c.seq(), c.description(), c.checkType(), c.specMin(), c.specMax(),
                    c.uom(), c.critical(), c.required());
        }
        InspectionPlanDetail created = loadDetail(newId);
        audit.record("QC_PLAN_VERSION_CREATED", "inspection_plan", newId, null, source.id(), created);
        return created;
    }

    @Transactional(readOnly = true)
    Optional<ActivePlan> resolveActivePlan(String appliesTo, UUID itemId, UUID categoryId) {
        String type = normalizeAppliesTo(appliesTo);
        List<ActivePlan> itemMatch = jdbc.query("""
                select id, code, plan_version, applies_to, item_id, category_id
                  from qc.inspection_plan
                 where applies_to = ? and status = 'ACTIVE' and item_id = ?
                 limit 1""", (rs, n) -> mapActive(rs), type, itemId);
        if (!itemMatch.isEmpty()) {
            return Optional.of(itemMatch.get(0));
        }
        if (categoryId == null) {
            return Optional.empty();
        }
        return jdbc.query("""
                select id, code, plan_version, applies_to, item_id, category_id
                  from qc.inspection_plan
                 where applies_to = ? and status = 'ACTIVE' and item_id is null and category_id = ?
                 limit 1""", (rs, n) -> mapActive(rs), type, categoryId).stream().findFirst();
    }

    @Transactional(readOnly = true)
    Optional<ActivePlan> findActiveById(UUID planId) {
        return jdbc.query("""
                select id, code, plan_version, applies_to, item_id, category_id
                  from qc.inspection_plan
                 where id = ? and status = 'ACTIVE'""", (rs, n) -> mapActive(rs), planId).stream().findFirst();
    }

    private InspectionPlanDetail lockAndLoad(UUID id) {
        List<UUID> locked = jdbc.query("select id from qc.inspection_plan where id = ? for update",
                (rs, n) -> rs.getObject("id", UUID.class), id);
        if (locked.isEmpty()) {
            throw new NotFoundException("Inspection plan not found");
        }
        return loadDetail(id);
    }

    private InspectionPlanDetail loadDetail(UUID id) {
        List<InspectionPlanDetail> rows = jdbc.query("""
                select id, code, name, applies_to, item_id, category_id, sampling_rule,
                       plan_version, status, description, version
                  from qc.inspection_plan where id = ?""", (rs, n) -> {
            UUID itemId = rs.getObject("item_id", UUID.class);
            UUID catId = rs.getObject("category_id", UUID.class);
            ItemInfo item = itemId == null ? null : items.find(itemId).orElse(null);
            CategoryInfo cat = catId == null ? null : items.findCategory(catId).orElse(null);
            return new InspectionPlanDetail(
                    rs.getObject("id", UUID.class),
                    rs.getString("code"),
                    rs.getString("name"),
                    rs.getString("applies_to"),
                    itemId,
                    item == null ? null : item.code(),
                    item == null ? null : item.name(),
                    catId,
                    cat == null ? null : cat.code(),
                    cat == null ? null : cat.name(),
                    parseMap(rs.getString("sampling_rule")),
                    rs.getInt("plan_version"),
                    rs.getString("status"),
                    rs.getString("description"),
                    rs.getLong("version"),
                    loadChecklist(id));
        }, id);
        if (rows.isEmpty()) {
            throw new NotFoundException("Inspection plan not found");
        }
        return rows.get(0);
    }

    private List<ChecklistItemResponse> loadChecklist(UUID planId) {
        return jdbc.query("""
                select id, seq, description, check_type, spec_min, spec_max, uom, critical, required
                  from qc.checklist_item where plan_id = ? order by seq""",
                (rs, n) -> new ChecklistItemResponse(
                        rs.getObject("id", UUID.class),
                        rs.getInt("seq"),
                        rs.getString("description"),
                        rs.getString("check_type"),
                        rs.getBigDecimal("spec_min"),
                        rs.getBigDecimal("spec_max"),
                        rs.getString("uom"),
                        rs.getBoolean("critical"),
                        rs.getBoolean("required")),
                planId);
    }

    private void insertChecklist(UUID planId, List<ChecklistItemRequest> itemsReq) {
        for (ChecklistItemRequest c : itemsReq) {
            jdbc.update("""
                    insert into qc.checklist_item(id, plan_id, seq, description, check_type, spec_min, spec_max, uom, critical, required)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                    UUID.randomUUID(), planId, c.seq(), c.description().trim(),
                    c.checkType().trim().toUpperCase(Locale.ROOT),
                    c.specMin(), c.specMax(), blankToNull(c.uom()), c.critical(), c.required());
        }
    }

    private static void validateChecklist(List<ChecklistItemRequest> list) {
        Set<Integer> seqs = new HashSet<>();
        for (ChecklistItemRequest c : list) {
            if (!seqs.add(c.seq())) {
                throw new BusinessRuleException("Duplicate checklist sequence number: " + c.seq());
            }
            String ct = c.checkType() == null ? "" : c.checkType().trim().toUpperCase(Locale.ROOT);
            if (!QcValidation.CHECK_TYPES.contains(ct)) {
                throw new BusinessRuleException("Unsupported checkType: " + c.checkType());
            }
            if (c.specMin() != null && c.specMax() != null && c.specMin().compareTo(c.specMax()) > 0) {
                throw new BusinessRuleException("Checklist seq " + c.seq() + ": specMin cannot exceed specMax");
            }
        }
    }

    private void requireOrgManage() {
        if (!scope.current().isOrgWide("QC_PLAN_MANAGE")) {
            throw new AccessDeniedException("Organization-wide QC_PLAN_MANAGE is required");
        }
    }

    private static String normalizeAppliesTo(String raw) {
        String s = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
        if (!QcValidation.PLAN_TYPES.contains(s)) {
            throw new BusinessRuleException("appliesTo must be INCOMING, IN_PROCESS, or FINAL");
        }
        return s;
    }

    private String toJson(Map<String, Object> map) {
        return json.writeValueAsString(map == null ? Map.of() : map);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseMap(String raw) {
        if (raw == null || raw.isBlank()) {
            return Map.of();
        }
        Map<String, Object> parsed = json.readValue(raw, Map.class);
        return parsed == null ? Map.of() : parsed;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static ActivePlan mapActive(ResultSet rs) throws SQLException {
        return new ActivePlan(
                rs.getObject("id", UUID.class),
                rs.getString("code"),
                rs.getInt("plan_version"),
                rs.getString("applies_to"),
                rs.getObject("item_id", UUID.class),
                rs.getObject("category_id", UUID.class));
    }

    private static UUID currentStaff() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof AuditablePrincipal p) {
            return p.auditId();
        }
        throw new AccessDeniedException("Not authenticated");
    }

    private record PlanRow(UUID id, String code, String name, String appliesTo, UUID itemId, UUID categoryId,
                           int planVersion, String status, int itemCount, java.time.Instant updatedAt) { }
}
