package com.pms.routing;

import com.pms.approval.ApprovalService;
import com.pms.approval.ApprovalSubmitCommand;
import com.pms.item.ItemInfo;
import com.pms.item.ItemQuery;
import com.pms.platform.audit.AuditService;
import com.pms.platform.audit.AuditablePrincipal;
import com.pms.platform.scope.ScopeContext;
import com.pms.platform.scope.ScopeGuard;
import com.pms.platform.scope.WorkstationDirectory;
import com.pms.platform.scope.WorkstationDirectory.WorkstationRef;
import com.pms.platform.web.BusinessRuleException;
import com.pms.platform.web.ConflictException;
import com.pms.platform.web.NotFoundException;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Routings: one global routing per manufactured item with versions DRAFT → IN_REVIEW → APPROVED → SUPERSEDED/RETIRED, the same
 * rules as BOMs (author-only drafts, approver ≠ submitter, frozen once approved). Factories bind their own workstations to the
 * operations of an APPROVED version; those assignments are factory data and stay editable.
 */
@Service
@Transactional
class RoutingService {

    private static final String VIEW = "ROUTING_VIEW", MANAGE = "ROUTING_MANAGE", APPROVE = "ROUTING_APPROVE", ASSIGN = "ROUTING_ASSIGN";
    private static final Set<String> MANUFACTURED_KINDS = Set.of("FINISHED_GOOD", "SEMI_FINISHED");

    private final JdbcTemplate jdbc;
    private final ItemQuery items;
    private final WorkstationDirectory workstations;
    private final ScopeGuard scope;
    private final AuditService audit;
    private final Clock clock;
    private final ApprovalService approvals;

    RoutingService(JdbcTemplate jdbc, ItemQuery items, WorkstationDirectory workstations, ScopeGuard scope,
                   AuditService audit, Clock clock, ApprovalService approvals) {
        this.jdbc = jdbc;
        this.items = items;
        this.workstations = workstations;
        this.scope = scope;
        this.audit = audit;
        this.clock = clock;
        this.approvals = approvals;
    }

    // ------------------------------------------------------------ queries
    @Transactional(readOnly = true)
    List<RoutingSummary> list(String q, UUID itemId) {
        StringBuilder sql = new StringBuilder("""
                select r.id, r.item_id, i.code, i.name, r.status, cv.version_no current_no, ov.version_no open_no, ov.status open_status
                  from rtg.routing r join item.item i on i.id = r.item_id
                  left join rtg.routing_version cv on cv.id = r.current_version_id
                  left join rtg.routing_version ov on ov.routing_id = r.id and ov.status in ('DRAFT','IN_REVIEW')
                 where 1 = 1""");
        List<Object> args = new ArrayList<>();
        if (q != null && !q.isBlank()) {
            sql.append(" and (i.code ilike ? or i.name ilike ?)");
            String like = "%" + q.trim() + "%";
            args.add(like);
            args.add(like);
        }
        if (itemId != null) {
            sql.append(" and r.item_id = ?");
            args.add(itemId);
        }
        sql.append(" order by i.code");
        return jdbc.query(sql.toString(), (rs, n) -> new RoutingSummary(rs.getObject("id", UUID.class), rs.getObject("item_id", UUID.class),
                rs.getString("code"), rs.getString("name"), rs.getString("status"), (Integer) rs.getObject("current_no"),
                (Integer) rs.getObject("open_no"), rs.getString("open_status")), args.toArray());
    }

    @Transactional(readOnly = true)
    RoutingResponse get(UUID id) {
        return toRoutingResponse(id);
    }

    @Transactional(readOnly = true)
    RoutingVersionResponse version(UUID routingId, int no) {
        return toResponse(loadVersion(routingId, no, false));
    }

    @Transactional(readOnly = true)
    List<WorkstationResponse> workstations(UUID factoryId) {
        if (!scope.current().can(VIEW, factoryId)) throw new NotFoundException("Factory not found");
        return workstations.workstationsOfFactory(factoryId).stream()
                .map(w -> new WorkstationResponse(w.id(), w.factoryId(), w.code(), w.name(), w.type(), w.active())).toList();
    }

    // ------------------------------------------------------------ commands
    RoutingVersionResponse create(CreateRoutingRequest req) {
        requireOrgWide(MANAGE);
        ItemInfo item = items.find(req.itemId()).orElseThrow(() -> new NotFoundException("Item not found"));
        if (!item.active()) throw new BusinessRuleException("Item " + item.code() + " is inactive");
        if (!MANUFACTURED_KINDS.contains(item.kind())) {
            throw new BusinessRuleException("Item " + item.code() + " is " + item.kind() + "; only finished or semi-finished goods have a routing");
        }
        Integer existing = jdbc.queryForObject("select count(*) from rtg.routing where item_id = ?", Integer.class, item.id());
        if (existing != null && existing > 0) throw new ConflictException("Item " + item.code() + " already has a routing; add a new version to it");
        validateContent(req.content());
        UUID routingId = UUID.randomUUID(), versionId = UUID.randomUUID(), me = currentStaff();
        jdbc.update("insert into rtg.routing(id, item_id, created_by, updated_by) values (?, ?, ?, ?)", routingId, item.id(), me, me);
        jdbc.update("insert into rtg.routing_version(id, routing_id, version_no, change_note, created_by, updated_by) values (?, ?, 1, ?, ?, ?)",
                versionId, routingId, blankToNull(req.content().changeNote()), me, me);
        insertOperations(versionId, req.content().operations());
        RoutingVersionResponse res = toResponse(loadVersion(routingId, 1, false));
        audit.record("ROUTING_CREATED", "routing", routingId, null, null, res);
        return res;
    }

    RoutingVersionResponse newVersion(UUID routingId) {
        requireOrgWide(MANAGE);
        lockRouting(routingId);
        Integer open = jdbc.queryForObject("select count(*) from rtg.routing_version where routing_id = ? and status in ('DRAFT','IN_REVIEW')", Integer.class, routingId);
        if (open != null && open > 0) throw new ConflictException("This routing already has a version being drafted or reviewed");
        VersionRow latest = jdbc.queryForObject("select * from rtg.routing_version where routing_id = ? order by version_no desc limit 1", this::mapVersion, routingId);
        UUID me = currentStaff(), versionId = UUID.randomUUID();
        int no = latest.versionNo() + 1;
        jdbc.update("insert into rtg.routing_version(id, routing_id, version_no, created_by, updated_by) values (?, ?, ?, ?, ?)", versionId, routingId, no, me, me);
        jdbc.update("""
                insert into rtg.routing_operation(routing_version_id, seq, name, workstation_type, setup_min, run_min_per_unit, qc_required, description, ideal_cycle_seconds)
                select ?, seq, name, workstation_type, setup_min, run_min_per_unit, qc_required, description, ideal_cycle_seconds
                  from rtg.routing_operation where routing_version_id = ?""", versionId, latest.id());
        RoutingVersionResponse res = toResponse(loadVersion(routingId, no, false));
        audit.record("ROUTING_VERSION_CREATED", "routing_version", versionId, null, null, res);
        return res;
    }

    RoutingVersionResponse update(UUID routingId, int no, RoutingVersionRequest req) {
        requireOrgWide(MANAGE);
        VersionRow v = loadVersion(routingId, no, true);
        requireCreator(v);
        requireStatus(v, "DRAFT", "Only a draft can be edited");
        if (req.version() == null || req.version() != v.version()) {
            throw new ConflictException("The version was changed by someone else; reload and try again");
        }
        validateContent(req);
        RoutingVersionResponse before = toResponse(v);
        jdbc.update("update rtg.routing_version set change_note = ?, updated_by = ?, updated_at = now(), version = version + 1 where id = ?",
                blankToNull(req.changeNote()), currentStaff(), v.id());
        jdbc.update("delete from rtg.routing_operation where routing_version_id = ?", v.id());
        insertOperations(v.id(), req.operations());
        RoutingVersionResponse res = toResponse(loadVersion(routingId, no, false));
        audit.record("ROUTING_VERSION_UPDATED", "routing_version", v.id(), null, before, res);
        return res;
    }

    void discard(UUID routingId, int no) {
        requireOrgWide(MANAGE);
        VersionRow v = loadVersion(routingId, no, true);
        requireCreator(v);
        requireStatus(v, "DRAFT", "Only a draft can be discarded");
        RoutingVersionResponse before = toResponse(v);
        jdbc.update("delete from rtg.routing_operation where routing_version_id = ?", v.id());
        jdbc.update("delete from rtg.routing_version where id = ?", v.id());
        Integer left = jdbc.queryForObject("select count(*) from rtg.routing_version where routing_id = ?", Integer.class, routingId);
        if (left != null && left == 0) jdbc.update("delete from rtg.routing where id = ?", routingId);
        audit.record("ROUTING_VERSION_DISCARDED", "routing_version", v.id(), null, before, null);
    }

    RoutingVersionResponse submit(UUID routingId, int no) {
        requireOrgWide(MANAGE);
        VersionRow v = loadVersion(routingId, no, true);
        requireCreator(v);
        requireStatus(v, "DRAFT", "Only a draft can be submitted");
        validateStored(v);
        jdbc.update("update rtg.routing_version set status = 'IN_REVIEW', submitted_by = ?, decision_note = null, decided_at = null, updated_by = ?, updated_at = now(), version = version + 1 where id = ?",
                currentStaff(), currentStaff(), v.id());
        RoutingVersionResponse res = toResponse(loadVersion(routingId, no, false));
        audit.record("ROUTING_VERSION_SUBMITTED", "routing_version", v.id(), null, null, res);
        approvals.submit(new ApprovalSubmitCommand(
                "ROUTING_VERSION", v.id(), "Routing v" + res.versionNo(), null, null, currentStaff(),
                Map.of("operation_count", res.operations().size()), null));
        return toResponse(loadVersion(routingId, no, false));
    }

    RoutingVersionResponse approve(UUID routingId, int no, String note) {
        requireOrgWide(APPROVE);
        lockRouting(routingId);
        VersionRow v = loadVersion(routingId, no, true);
        requireStatus(v, "IN_REVIEW", "Only a version in review can be approved");
        approvals.approveByDocument("ROUTING_VERSION", v.id(), note, "WEB", null);
        return toResponse(loadVersion(routingId, no, false));
    }

    RoutingVersionResponse reject(UUID routingId, int no, String note) {
        requireOrgWide(APPROVE);
        VersionRow v = loadVersion(routingId, no, true);
        requireStatus(v, "IN_REVIEW", "Only a version in review can be rejected");
        approvals.rejectByDocument("ROUTING_VERSION", v.id(), note, "WEB", null);
        return toResponse(loadVersion(routingId, no, false));
    }

    void completeApproval(UUID versionId, UUID decidedBy, String note) {
        VersionRow v = loadVersionById(versionId, true);
        lockRouting(v.routingId());
        requireStatus(v, "IN_REVIEW", "Only a version in review can be approved");
        validateStored(v);
        jdbc.update("update rtg.routing_version set status = 'SUPERSEDED', updated_by = ?, updated_at = now(), version = version + 1 where routing_id = ? and status = 'APPROVED'",
                decidedBy, v.routingId());
        jdbc.update("""
                update rtg.routing_version set status = 'APPROVED', approved_by = ?, decided_at = ?, decision_note = ?, updated_by = ?, updated_at = now(), version = version + 1
                 where id = ?""", decidedBy, Timestamp.from(Instant.now(clock)), blankToNull(note), decidedBy, v.id());
        jdbc.update("update rtg.routing set current_version_id = ?, status = 'ACTIVE', updated_by = ?, updated_at = now(), version = version + 1 where id = ?", v.id(), decidedBy, v.routingId());
        RoutingVersionResponse res = toResponse(loadVersion(v.routingId(), v.versionNo(), false));
        audit.record("ROUTING_VERSION_APPROVED", "routing_version", v.id(), null, null, res);
    }

    void completeRejection(UUID versionId, UUID decidedBy, String reason) {
        VersionRow v = loadVersionById(versionId, true);
        requireStatus(v, "IN_REVIEW", "Only a version in review can be rejected");
        jdbc.update("update rtg.routing_version set status = 'DRAFT', decision_note = ?, decided_at = ?, approved_by = ?, updated_by = ?, updated_at = now(), version = version + 1 where id = ?",
                reason.trim(), Timestamp.from(Instant.now(clock)), decidedBy, decidedBy, v.id());
        RoutingVersionResponse res = toResponse(loadVersion(v.routingId(), v.versionNo(), false));
        audit.record("ROUTING_VERSION_REJECTED", "routing_version", v.id(), null, null, res);
    }

    void completeCancellation(UUID versionId, UUID actorId) {
        VersionRow v = loadVersionById(versionId, true);
        if (!"IN_REVIEW".equals(v.status())) {
            return;
        }
        jdbc.update("update rtg.routing_version set status = 'DRAFT', updated_by = ?, updated_at = now(), version = version + 1 where id = ?",
                actorId, v.id());
    }

    RoutingVersionResponse retire(UUID routingId, int no, String note) {
        requireOrgWide(APPROVE);
        lockRouting(routingId);
        VersionRow v = loadVersion(routingId, no, true);
        requireStatus(v, "APPROVED", "Only the approved version can be retired");
        jdbc.update("update rtg.routing set current_version_id = null, updated_by = ?, updated_at = now(), version = version + 1 where id = ?", currentStaff(), routingId);
        jdbc.update("update rtg.routing_version set status = 'RETIRED', decision_note = ?, decided_at = ?, updated_by = ?, updated_at = now(), version = version + 1 where id = ?",
                blankToNull(note), Timestamp.from(Instant.now(clock)), currentStaff(), v.id());
        RoutingVersionResponse res = toResponse(loadVersion(routingId, no, false));
        audit.record("ROUTING_VERSION_RETIRED", "routing_version", v.id(), null, null, res);
        return res;
    }

    // ------------------------------------------------------------ workstation assignment
    RoutingVersionResponse assign(UUID routingId, int no, int seq, UUID factoryId, UUID workstationId) {
        requireFactoryAssign(factoryId);
        VersionRow v = loadVersion(routingId, no, false);
        requireStatus(v, "APPROVED", "Workstations can only be assigned on the approved version");
        OperationRow op = operation(v.id(), seq);
        WorkstationRef w = workstations.findWorkstation(workstationId).orElseThrow(() -> new BusinessRuleException("Workstation not found"));
        if (!w.factoryId().equals(factoryId)) throw new BusinessRuleException("Workstation " + w.code() + " does not belong to this factory");
        if (!w.active()) throw new BusinessRuleException("Workstation " + w.code() + " is inactive");
        if (w.type() == null || !w.type().trim().equalsIgnoreCase(op.workstationType())) {
            throw new BusinessRuleException("Workstation " + w.code() + " is of type " + (w.type() == null ? "(none)" : w.type()) + "; operation " + seq + " needs " + op.workstationType());
        }
        UUID me = currentStaff();
        jdbc.update("""
                insert into rtg.operation_assignment(routing_operation_id, factory_id, workstation_id, created_by, updated_by) values (?, ?, ?, ?, ?)
                on conflict (routing_operation_id, factory_id) do update set workstation_id = excluded.workstation_id, updated_by = excluded.updated_by, updated_at = now()""",
                op.id(), factoryId, workstationId, me, me);
        audit.record("ROUTING_ASSIGNMENT_SET", "routing_operation", op.id(), factoryId, null, new AssignmentResponse(factoryId, workstationId, w.code()));
        return toResponse(v);
    }

    RoutingVersionResponse unassign(UUID routingId, int no, int seq, UUID factoryId) {
        requireFactoryAssign(factoryId);
        VersionRow v = loadVersion(routingId, no, false);
        OperationRow op = operation(v.id(), seq);
        int removed = jdbc.update("delete from rtg.operation_assignment where routing_operation_id = ? and factory_id = ?", op.id(), factoryId);
        if (removed == 0) throw new NotFoundException("No workstation is assigned to this operation in that factory");
        audit.record("ROUTING_ASSIGNMENT_CLEARED", "routing_operation", op.id(), factoryId, null, null);
        return toResponse(v);
    }

    /** Factory not visible ⇒ 404; visible but without the permission ⇒ 403. */
    private void requireFactoryAssign(UUID factoryId) {
        ScopeContext ctx = scope.current();
        if (!ctx.can(VIEW, factoryId)) throw new NotFoundException("Factory not found");
        if (!ctx.can(ASSIGN, factoryId)) throw new AccessDeniedException("Missing " + ASSIGN + " for this factory");
    }

    // ------------------------------------------------------------ rules
    private void requireOrgWide(String permission) {
        if (!scope.orgWide(permission)) throw new AccessDeniedException("Organization-wide " + permission + " required");
    }

    private void requireCreator(VersionRow v) {
        if (!currentStaff().equals(v.createdBy())) throw new AccessDeniedException("Only the person who created this version can do this");
    }

    private static void requireStatus(VersionRow v, String expected, String message) {
        if (!v.status().equals(expected)) throw new ConflictException(message + " (current status: " + v.status() + ")");
    }

    private void validateStored(VersionRow v) {
        validateContent(new RoutingVersionRequest(v.changeNote(), operations(v.id()).stream()
                .map(o -> new OperationRequest(o.seq(), o.name(), o.workstationType(), o.setupMin(), o.runMinPerUnit(), o.qcRequired(), o.description(), o.idealCycleSeconds())).toList(), v.version()));
    }

    private void validateContent(RoutingVersionRequest req) {
        if (req.operations() == null || req.operations().isEmpty()) throw new BusinessRuleException("A routing needs at least one operation");
        Set<Integer> seen = new HashSet<>();
        for (OperationRequest o : req.operations()) {
            String prefix = "Operation " + o.seq() + ": ";
            if (!seen.add(o.seq())) throw new BusinessRuleException(prefix + "sequence number is used twice");
            if (o.workstationType().isBlank()) throw new BusinessRuleException(prefix + "workstation type is required");
            if (o.setupMin() != null && o.setupMin().signum() < 0) throw new BusinessRuleException(prefix + "setup time cannot be negative");
            if (o.runMinPerUnit() != null && o.runMinPerUnit().signum() < 0) throw new BusinessRuleException(prefix + "run time cannot be negative");
            if (o.idealCycleSeconds() != null && o.idealCycleSeconds().signum() <= 0) throw new BusinessRuleException(prefix + "ideal cycle seconds must be positive");
        }
    }

    // ------------------------------------------------------------ persistence helpers
    private record VersionRow(UUID id, UUID routingId, int versionNo, String status, String changeNote, UUID createdBy, UUID submittedBy,
                              UUID approvedBy, Instant decidedAt, String decisionNote, long version) { }

    private record OperationRow(UUID id, int seq, String name, String workstationType, BigDecimal setupMin, BigDecimal runMinPerUnit, boolean qcRequired,
                                String description, BigDecimal idealCycleSeconds) { }

    private VersionRow mapVersion(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        Timestamp decided = rs.getTimestamp("decided_at");
        return new VersionRow(rs.getObject("id", UUID.class), rs.getObject("routing_id", UUID.class), rs.getInt("version_no"), rs.getString("status"),
                rs.getString("change_note"), rs.getObject("created_by", UUID.class), rs.getObject("submitted_by", UUID.class), rs.getObject("approved_by", UUID.class),
                decided == null ? null : decided.toInstant(), rs.getString("decision_note"), rs.getLong("version"));
    }

    private VersionRow loadVersion(UUID routingId, int no, boolean lock) {
        try {
            return jdbc.queryForObject("select * from rtg.routing_version where routing_id = ? and version_no = ?" + (lock ? " for update" : ""), this::mapVersion, routingId, no);
        } catch (EmptyResultDataAccessException e) {
            throw new NotFoundException("Routing version not found");
        }
    }

    private VersionRow loadVersionById(UUID versionId, boolean lock) {
        try {
            return jdbc.queryForObject("select * from rtg.routing_version where id = ?" + (lock ? " for update" : ""), this::mapVersion, versionId);
        } catch (EmptyResultDataAccessException e) {
            throw new NotFoundException("Routing version not found");
        }
    }

    private void lockRouting(UUID routingId) {
        try {
            jdbc.queryForObject("select id from rtg.routing where id = ? for update", UUID.class, routingId);
        } catch (EmptyResultDataAccessException e) {
            throw new NotFoundException("Routing not found");
        }
    }

    private OperationRow operation(UUID versionId, int seq) {
        return operations(versionId).stream().filter(o -> o.seq() == seq).findFirst().orElseThrow(() -> new NotFoundException("Operation not found"));
    }

    private void insertOperations(UUID versionId, List<OperationRequest> ops) {
        for (OperationRequest o : ops) {
            jdbc.update("""
                    insert into rtg.routing_operation(routing_version_id, seq, name, workstation_type, setup_min, run_min_per_unit, qc_required, description, ideal_cycle_seconds)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?)""", versionId, o.seq(), o.name().trim(), o.workstationType().trim().toUpperCase(),
                    o.setupMin() == null ? BigDecimal.ZERO : o.setupMin(), o.runMinPerUnit() == null ? BigDecimal.ZERO : o.runMinPerUnit(),
                    o.qcRequired() != null && o.qcRequired(), blankToNull(o.description()), o.idealCycleSeconds());
        }
    }

    private List<OperationRow> operations(UUID versionId) {
        return jdbc.query("select id, seq, name, workstation_type, setup_min, run_min_per_unit, qc_required, description, ideal_cycle_seconds from rtg.routing_operation where routing_version_id = ? order by seq",
                (rs, n) -> new OperationRow(rs.getObject("id", UUID.class), rs.getInt("seq"), rs.getString("name"), rs.getString("workstation_type"),
                        rs.getBigDecimal("setup_min"), rs.getBigDecimal("run_min_per_unit"), rs.getBoolean("qc_required"), rs.getString("description"),
                        rs.getBigDecimal("ideal_cycle_seconds")), versionId);
    }

    /** Assignments are shown only for factories the caller can view. */
    private List<AssignmentResponse> assignments(UUID operationId) {
        Set<UUID> visible = scope.current().factoryIds(VIEW);
        return jdbc.query("select factory_id, workstation_id from rtg.operation_assignment where routing_operation_id = ? order by factory_id",
                (rs, n) -> {
                    UUID factory = rs.getObject("factory_id", UUID.class), ws = rs.getObject("workstation_id", UUID.class);
                    return new AssignmentResponse(factory, ws, workstations.findWorkstation(ws).map(WorkstationRef::code).orElse(null));
                }, operationId).stream().filter(a -> visible.contains(a.factoryId())).toList();
    }

    private RoutingVersionResponse toResponse(VersionRow v) {
        List<OperationResponse> ops = operations(v.id()).stream().map(o -> new OperationResponse(o.seq(), o.name(), o.workstationType(), o.setupMin(),
                o.runMinPerUnit(), o.qcRequired(), o.description(), o.idealCycleSeconds(), assignments(o.id()))).toList();
        return new RoutingVersionResponse(v.id(), v.routingId(), v.versionNo(), v.status(), v.changeNote(), v.createdBy(), v.submittedBy(), v.approvedBy(),
                v.decidedAt(), v.decisionNote(), v.version(), ops);
    }

    private RoutingResponse toRoutingResponse(UUID id) {
        try {
            java.util.Map<String, Object> r = jdbc.queryForMap("""
                    select r.item_id, i.code, i.name, r.status, r.current_version_id, cv.version_no current_no
                      from rtg.routing r join item.item i on i.id = r.item_id left join rtg.routing_version cv on cv.id = r.current_version_id where r.id = ?""", id);
            List<RoutingVersionSummary> versions = jdbc.query("""
                    select id, version_no, status, created_by, created_at, decided_at, change_note from rtg.routing_version where routing_id = ? order by version_no desc""",
                    (rs, n) -> new RoutingVersionSummary(rs.getObject("id", UUID.class), rs.getInt("version_no"), rs.getString("status"), rs.getObject("created_by", UUID.class),
                            rs.getTimestamp("created_at").toInstant(), rs.getTimestamp("decided_at") == null ? null : rs.getTimestamp("decided_at").toInstant(),
                            rs.getString("change_note")), id);
            return new RoutingResponse(id, (UUID) r.get("item_id"), (String) r.get("code"), (String) r.get("name"), (String) r.get("status"),
                    (UUID) r.get("current_version_id"), (Integer) r.get("current_no"), versions);
        } catch (EmptyResultDataAccessException e) {
            throw new NotFoundException("Routing not found");
        }
    }

    private static UUID currentStaff() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof AuditablePrincipal p) return p.auditId();
        throw new AccessDeniedException("Not authenticated");
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
