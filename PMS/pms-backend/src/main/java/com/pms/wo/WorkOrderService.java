package com.pms.wo;

import com.pms.bom.BomQuery;
import com.pms.bom.BomQuery.ApprovedBom;
import com.pms.item.ItemInfo;
import com.pms.item.ItemQuery;
import com.pms.item.UomService;
import com.pms.platform.audit.AuditService;
import com.pms.platform.audit.AuditablePrincipal;
import com.pms.platform.numbering.NumberingService;
import com.pms.platform.scope.FactoryDirectory;
import com.pms.platform.scope.FactoryDirectory.FactoryRef;
import com.pms.platform.scope.ScopeCatalog;
import com.pms.platform.scope.ScopeContext;
import com.pms.platform.scope.ScopeGuard;
import com.pms.platform.scope.WorkstationDirectory;
import com.pms.platform.scope.WorkstationDirectory.WorkstationRef;
import com.pms.platform.web.BusinessRuleException;
import com.pms.platform.web.ConflictException;
import com.pms.platform.web.NotFoundException;
import com.pms.routing.RoutingQuery;
import com.pms.routing.RoutingQuery.ApprovedRouting;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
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
 * Work orders, slice 3c-1: DRAFT → RELEASED ⇄ ON_HOLD, and cancel. Release freezes the approved BOM and routing versions and writes
 * the scaled material requirements and operations, so later BOM/routing changes never alter the order. No stock moves here.
 */
@Service
@Transactional
class WorkOrderService {

    private static final String VIEW = "WO_VIEW", MANAGE = "WO_MANAGE", RELEASE = "WO_RELEASE";
    private static final Set<String> MANUFACTURED_KINDS = Set.of("FINISHED_GOOD", "SEMI_FINISHED");
    private static final int CALC_SCALE = 10;

    private final JdbcTemplate jdbc;
    private final ItemQuery items;
    private final UomService uoms;
    private final BomQuery boms;
    private final RoutingQuery routings;
    private final ScopeCatalog catalog;
    private final FactoryDirectory factories;
    private final WorkstationDirectory workstations;
    private final NumberingService numbering;
    private final ScopeGuard scope;
    private final AuditService audit;
    private final Clock clock;

    WorkOrderService(JdbcTemplate jdbc, ItemQuery items, UomService uoms, BomQuery boms, RoutingQuery routings, ScopeCatalog catalog,
                     FactoryDirectory factories, WorkstationDirectory workstations, NumberingService numbering, ScopeGuard scope, AuditService audit, Clock clock) {
        this.jdbc = jdbc;
        this.items = items;
        this.uoms = uoms;
        this.boms = boms;
        this.routings = routings;
        this.catalog = catalog;
        this.factories = factories;
        this.workstations = workstations;
        this.numbering = numbering;
        this.scope = scope;
        this.audit = audit;
        this.clock = clock;
    }

    // ------------------------------------------------------------ queries
    @Transactional(readOnly = true)
    List<WorkOrderSummary> list(String status, UUID factoryId, String q) {
        Set<UUID> visible = scope.current().factoryIds(VIEW);
        if (visible.isEmpty()) return List.of();
        StringBuilder sql = new StringBuilder("select id, no, factory_id, item_id, item_code, item_name, planned_qty, uom, status, planned_start, priority, created_at from wo.work_order where factory_id in (" + String.join(",", java.util.Collections.nCopies(visible.size(), "?")) + ")");
        List<Object> args = new ArrayList<>(visible);
        if (status != null && !status.isBlank()) {
            sql.append(" and status = ?");
            args.add(parseStatus(status));
        }
        if (factoryId != null) {
            sql.append(" and factory_id = ?");
            args.add(factoryId);
        }
        if (q != null && !q.isBlank()) {
            sql.append(" and (no ilike ? or item_code ilike ? or item_name ilike ?)");
            String like = "%" + q.trim() + "%";
            args.add(like);
            args.add(like);
            args.add(like);
        }
        sql.append(" order by created_at desc");
        return jdbc.query(sql.toString(), (rs, n) -> new WorkOrderSummary(rs.getObject("id", UUID.class), rs.getString("no"), rs.getObject("factory_id", UUID.class),
                rs.getObject("item_id", UUID.class), rs.getString("item_code"), rs.getString("item_name"), rs.getBigDecimal("planned_qty"), rs.getString("uom"),
                rs.getString("status"), localDate(rs.getDate("planned_start")), rs.getInt("priority"), rs.getTimestamp("created_at").toInstant()), args.toArray());
    }

    @Transactional(readOnly = true)
    WorkOrderResponse get(UUID id) {
        Row w = load(id, false);
        require(w, VIEW);
        return toResponse(w);
    }

    // ------------------------------------------------------------ commands
    WorkOrderResponse create(WorkOrderRequest req) {
        requireFactory(req.factoryId(), MANAGE);
        Checked c = validate(req);
        FactoryRef ref = factories.find(req.factoryId()).orElseThrow(() -> new NotFoundException("Factory not found"));
        UUID id = UUID.randomUUID(), me = currentStaff();
        String no = numbering.next(ref.id(), ref.code(), "WO", ZoneId.of(ref.timezone()));
        jdbc.update("""
                insert into wo.work_order(id, no, factory_id, item_id, item_code, item_name, planned_qty, uom, planned_base_qty, planned_start, planned_end, priority,
                    output_warehouse_id, created_by, updated_by) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                id, no, req.factoryId(), c.item().id(), c.item().code(), c.item().name(), req.plannedQty(), req.uom().trim().toUpperCase(), c.baseQty(),
                sqlDate(req.plannedStart()), sqlDate(req.plannedEnd()), req.priority() == null ? 5 : req.priority(), req.outputWarehouseId(), me, me);
        history(id, null, "DRAFT", null);
        WorkOrderResponse res = toResponse(load(id, false));
        audit.record("WORK_ORDER_CREATED", "work_order", id, req.factoryId(), null, res);
        return res;
    }

    WorkOrderResponse update(UUID id, WorkOrderRequest req) {
        Row w = load(id, true);
        require(w, MANAGE);
        requireStatus(w, "DRAFT", "Only a draft work order can be edited");
        if (!req.factoryId().equals(w.factoryId())) throw new BusinessRuleException("The factory of a work order cannot change");
        if (req.version() == null || req.version() != w.version()) throw new ConflictException("The work order was changed by someone else; reload and try again");
        Checked c = validate(req);
        WorkOrderResponse before = toResponse(w);
        jdbc.update("""
                update wo.work_order set item_id = ?, item_code = ?, item_name = ?, planned_qty = ?, uom = ?, planned_base_qty = ?, planned_start = ?, planned_end = ?,
                    priority = ?, output_warehouse_id = ?, updated_by = ?, updated_at = now(), version = version + 1 where id = ?""",
                c.item().id(), c.item().code(), c.item().name(), req.plannedQty(), req.uom().trim().toUpperCase(), c.baseQty(), sqlDate(req.plannedStart()),
                sqlDate(req.plannedEnd()), req.priority() == null ? 5 : req.priority(), req.outputWarehouseId(), currentStaff(), id);
        WorkOrderResponse res = toResponse(load(id, false));
        audit.record("WORK_ORDER_UPDATED", "work_order", id, w.factoryId(), before, res);
        return res;
    }

    WorkOrderResponse release(UUID id) {
        Row w = load(id, true);
        require(w, RELEASE);
        requireStatus(w, "DRAFT", "Only a draft work order can be released");
        ItemInfo item = items.find(w.itemId()).orElseThrow(() -> new BusinessRuleException("Item no longer exists"));
        if (!item.active() || !items.isActiveInFactory(item.id(), w.factoryId())) {
            throw new BusinessRuleException("Item " + item.code() + " is not active in this factory");
        }
        ApprovedBom bom = boms.currentApproved(w.itemId()).orElseThrow(() -> new BusinessRuleException("Item " + item.code() + " has no approved BOM"));
        BigDecimal inBomBase = uoms.convert(item.id(), w.plannedBaseQty(), item.baseUom(), bom.baseUom(), CALC_SCALE);
        BigDecimal scale = inBomBase.divide(bom.baseQty(), CALC_SCALE, RoundingMode.HALF_UP);
        BigDecimal yield = bom.yieldPct().divide(BigDecimal.valueOf(100), CALC_SCALE, RoundingMode.HALF_UP);

        List<Object[]> requirements = new ArrayList<>();
        for (BomQuery.Line l : bom.lines()) {
            String prefix = "BOM line " + l.lineNo() + ": ";
            ItemInfo comp = items.find(l.componentItemId()).orElseThrow(() -> new BusinessRuleException(prefix + "component no longer exists"));
            if (!comp.active()) throw new BusinessRuleException(prefix + "component " + comp.code() + " is inactive");
            BigDecimal factor;
            try {
                factor = uoms.factor(comp.id(), l.uom(), comp.baseUom());
            } catch (BusinessRuleException e) {
                throw new BusinessRuleException(prefix + e.getMessage());
            }
            BigDecimal keep = BigDecimal.ONE.subtract(l.scrapPct().divide(BigDecimal.valueOf(100), CALC_SCALE, RoundingMode.HALF_UP));
            BigDecimal required = l.qtyPerBase().multiply(factor).multiply(scale).divide(yield, CALC_SCALE, RoundingMode.HALF_UP)
                    .divide(keep, CALC_SCALE, RoundingMode.HALF_UP).setScale(4, RoundingMode.HALF_UP);
            if (required.signum() <= 0) required = new BigDecimal("0.0001");
            requirements.add(new Object[]{UUID.randomUUID(), id, l.lineNo(), comp.id(), comp.code(), comp.name(), required, comp.baseUom(), l.issueMethod(), l.optional()});
        }

        Optional<ApprovedRouting> routing = routings.currentApproved(w.itemId(), w.factoryId());
        List<Object[]> operations = new ArrayList<>();
        routing.ifPresent(r -> r.operations().forEach(o -> {
            BigDecimal minutes = o.setupMin().add(o.runMinPerUnit().multiply(w.plannedBaseQty())).setScale(2, RoundingMode.HALF_UP);
            String wsCode = o.workstationId() == null ? null : workstations.findWorkstation(o.workstationId()).map(WorkstationRef::code).orElse(null);
            operations.add(new Object[]{UUID.randomUUID(), id, o.seq(), o.operationId(), o.name(), o.workstationType(), o.workstationId(), wsCode, o.qcRequired(), minutes});
        }));

        for (Object[] r : requirements) {
            jdbc.update("""
                    insert into wo.wo_material_requirement(id, wo_id, line_no, component_item_id, component_code, component_name, required_qty, uom, issue_method, is_optional)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""", r);
        }
        for (Object[] o : operations) {
            jdbc.update("""
                    insert into wo.wo_operation(id, wo_id, seq, routing_operation_id, name, workstation_type, workstation_id, workstation_code, qc_required, planned_minutes)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""", o);
        }
        jdbc.update("""
                update wo.work_order set status = 'RELEASED', bom_version_id = ?, routing_version_id = ?, released_by = ?, released_at = ?, status_reason = null,
                    updated_by = ?, updated_at = now(), version = version + 1 where id = ?""",
                bom.versionId(), routing.map(ApprovedRouting::versionId).orElse(null), currentStaff(), Timestamp.from(Instant.now(clock)), currentStaff(), id);
        history(id, "DRAFT", "RELEASED", null);
        WorkOrderResponse res = toResponse(load(id, false));
        audit.record("WORK_ORDER_RELEASED", "work_order", id, w.factoryId(), null, res);
        return res;
    }

    WorkOrderResponse hold(UUID id, String reason) {
        Row w = load(id, true);
        require(w, MANAGE);
        if (!Set.of("RELEASED", "IN_PROGRESS").contains(w.status())) {
            throw new ConflictException("Only a released or in-progress work order can be put on hold (current status: " + w.status() + ")");
        }
        return transition(w, "ON_HOLD", reason.trim(), "WORK_ORDER_HELD");
    }

    WorkOrderResponse resume(UUID id) {
        Row w = load(id, true);
        require(w, MANAGE);
        requireStatus(w, "ON_HOLD", "Only a work order on hold can be resumed");
        List<String> before = jdbc.queryForList("select from_status from wo.wo_status_history where wo_id = ? and to_status = 'ON_HOLD' order by changed_at desc, id desc limit 1", String.class, w.id());
        return transition(w, before.isEmpty() || before.get(0) == null ? "RELEASED" : before.get(0), null, "WORK_ORDER_RESUMED");
    }

    WorkOrderResponse cancel(UUID id, String reason) {
        Row w = load(id, true);
        require(w, MANAGE);
        if (!Set.of("DRAFT", "RELEASED", "ON_HOLD").contains(w.status())) {
            throw new ConflictException("A work order that is " + w.status() + " cannot be cancelled");
        }
        BigDecimal issued = jdbc.queryForObject("select coalesce(sum(issued_qty - returned_qty), 0) from wo.wo_material_requirement where wo_id = ?", BigDecimal.class, id);
        if (issued != null && issued.signum() > 0) throw new ConflictException("Material is still issued to this work order; return it before cancelling");
        return transition(w, "CANCELLED", reason.trim(), "WORK_ORDER_CANCELLED");
    }

    private WorkOrderResponse transition(Row w, String to, String reason, String auditAction) {
        jdbc.update("update wo.work_order set status = ?, status_reason = ?, updated_by = ?, updated_at = now(), version = version + 1 where id = ?",
                to, reason, currentStaff(), w.id());
        history(w.id(), w.status(), to, reason);
        WorkOrderResponse res = toResponse(load(w.id(), false));
        audit.record(auditAction, "work_order", w.id(), w.factoryId(), null, res);
        return res;
    }

    // ------------------------------------------------------------ rules
    private record Checked(ItemInfo item, BigDecimal baseQty) { }

    private Checked validate(WorkOrderRequest req) {
        if (req.plannedQty().signum() <= 0) throw new BusinessRuleException("Planned quantity must be greater than zero");
        if (req.plannedStart() != null && req.plannedEnd() != null && req.plannedEnd().isBefore(req.plannedStart())) {
            throw new BusinessRuleException("Planned end cannot be before planned start");
        }
        ItemInfo item = items.find(req.itemId()).orElseThrow(() -> new BusinessRuleException("Item not found"));
        if (!item.active()) throw new BusinessRuleException("Item " + item.code() + " is inactive");
        if (!MANUFACTURED_KINDS.contains(item.kind())) {
            throw new BusinessRuleException("Item " + item.code() + " is " + item.kind() + "; only finished or semi-finished goods can be produced");
        }
        if (!items.isActiveInFactory(item.id(), req.factoryId())) throw new BusinessRuleException("Item " + item.code() + " is not active in this factory");
        BigDecimal base;
        try {
            base = uoms.convert(item.id(), req.plannedQty(), req.uom().trim().toUpperCase(), item.baseUom(), 4);
        } catch (BusinessRuleException e) {
            throw new BusinessRuleException("Unit " + req.uom().toUpperCase() + " cannot be converted to the item's base unit " + item.baseUom());
        }
        if (base.signum() <= 0) throw new BusinessRuleException("Planned quantity is too small to express in " + item.baseUom());
        if (req.outputWarehouseId() != null) {
            UUID wf = catalog.factoryOfWarehouse(req.outputWarehouseId()).orElseThrow(() -> new BusinessRuleException("Output warehouse not found"));
            if (!wf.equals(req.factoryId())) throw new BusinessRuleException("The output warehouse belongs to another factory");
        }
        return new Checked(item, base);
    }

    /** Factory not visible ⇒ 404; visible without the permission ⇒ 403. */
    private void requireFactory(UUID factoryId, String permission) {
        ScopeContext ctx = scope.current();
        if (!ctx.can(VIEW, factoryId)) throw new NotFoundException("Factory not found");
        if (!ctx.can(permission, factoryId)) throw new AccessDeniedException("Missing " + permission + " for this factory");
    }

    private void require(Row w, String permission) {
        if (!scope.current().can(VIEW, w.factoryId())) throw new NotFoundException("Work order not found");
        requireFactory(w.factoryId(), permission);
    }

    private static void requireStatus(Row w, String expected, String message) {
        if (!w.status().equals(expected)) throw new ConflictException(message + " (current status: " + w.status() + ")");
    }

    private static String parseStatus(String s) {
        String v = s.trim().toUpperCase();
        if (!Set.of("DRAFT", "PLANNED", "RELEASED", "IN_PROGRESS", "ON_HOLD", "COMPLETED", "CLOSED", "CANCELLED").contains(v)) throw new BusinessRuleException("Invalid status: " + s);
        return v;
    }

    // ------------------------------------------------------------ persistence helpers
    private record Row(UUID id, String no, UUID factoryId, UUID itemId, String itemCode, String itemName, BigDecimal plannedQty, String uom, BigDecimal plannedBaseQty,
                       String status, LocalDate plannedStart, LocalDate plannedEnd, int priority, UUID outputWarehouseId, UUID bomVersionId, UUID routingVersionId,
                       UUID releasedBy, Instant releasedAt, String statusReason, UUID createdBy, Instant createdAt, long version, BigDecimal completedBaseQty, Instant actualStart, Instant actualEnd) { }

    private Row load(UUID id, boolean lock) {
        try {
            return jdbc.queryForObject("select * from wo.work_order where id = ?" + (lock ? " for update" : ""), (rs, n) -> {
                Timestamp released = rs.getTimestamp("released_at");
                return new Row(rs.getObject("id", UUID.class), rs.getString("no"), rs.getObject("factory_id", UUID.class), rs.getObject("item_id", UUID.class),
                        rs.getString("item_code"), rs.getString("item_name"), rs.getBigDecimal("planned_qty"), rs.getString("uom"), rs.getBigDecimal("planned_base_qty"),
                        rs.getString("status"), localDate(rs.getDate("planned_start")), localDate(rs.getDate("planned_end")), rs.getInt("priority"),
                        rs.getObject("output_warehouse_id", UUID.class), rs.getObject("bom_version_id", UUID.class), rs.getObject("routing_version_id", UUID.class),
                        rs.getObject("released_by", UUID.class), released == null ? null : released.toInstant(), rs.getString("status_reason"),
                        rs.getObject("created_by", UUID.class), rs.getTimestamp("created_at").toInstant(), rs.getLong("version"), rs.getBigDecimal("completed_base_qty"),
                        instant(rs.getTimestamp("actual_start")), instant(rs.getTimestamp("actual_end")));
            }, id);
        } catch (EmptyResultDataAccessException e) {
            throw new NotFoundException("Work order not found");
        }
    }

    private void history(UUID woId, String from, String to, String reason) {
        jdbc.update("insert into wo.wo_status_history(wo_id, from_status, to_status, reason, changed_by) values (?, ?, ?, ?, ?)", woId, from, to, reason, currentStaff());
    }

    private WorkOrderResponse toResponse(Row w) {
        List<WoOperationResponse> ops = jdbc.query("""
                select seq, name, workstation_type, workstation_id, workstation_code, status, qc_required, planned_minutes from wo.wo_operation where wo_id = ? order by seq""",
                (rs, n) -> new WoOperationResponse(rs.getInt("seq"), rs.getString("name"), rs.getString("workstation_type"), rs.getObject("workstation_id", UUID.class),
                        rs.getString("workstation_code"), rs.getString("status"), rs.getBoolean("qc_required"), rs.getBigDecimal("planned_minutes")), w.id());
        List<WoRequirementResponse> reqs = jdbc.query("""
                select line_no, component_item_id, component_code, component_name, required_qty, uom, issue_method, is_optional, issued_qty, consumed_qty, returned_qty, scrapped_qty
                  from wo.wo_material_requirement where wo_id = ? order by line_no""",
                (rs, n) -> new WoRequirementResponse(rs.getInt("line_no"), rs.getObject("component_item_id", UUID.class), rs.getString("component_code"),
                        rs.getString("component_name"), rs.getBigDecimal("required_qty"), rs.getString("uom"), rs.getString("issue_method"), rs.getBoolean("is_optional"),
                        rs.getBigDecimal("issued_qty"), rs.getBigDecimal("consumed_qty"), rs.getBigDecimal("returned_qty"), rs.getBigDecimal("scrapped_qty")), w.id());
        List<StatusHistoryEntry> hist = jdbc.query("select from_status, to_status, reason, changed_by, changed_at from wo.wo_status_history where wo_id = ? order by changed_at, id",
                (rs, n) -> new StatusHistoryEntry(rs.getString("from_status"), rs.getString("to_status"), rs.getString("reason"), rs.getObject("changed_by", UUID.class),
                        rs.getTimestamp("changed_at").toInstant()), w.id());
        return new WorkOrderResponse(w.id(), w.no(), w.factoryId(), w.itemId(), w.itemCode(), w.itemName(), w.plannedQty(), w.uom(), w.plannedBaseQty(), w.status(),
                w.plannedStart(), w.plannedEnd(), w.priority(), w.outputWarehouseId(), w.bomVersionId(), w.routingVersionId(), w.releasedBy(), w.releasedAt(),
                w.statusReason(), w.createdBy(), w.createdAt(), w.version(), w.completedBaseQty(), w.actualStart(), w.actualEnd(), ops, reqs, hist);
    }

    private static Instant instant(Timestamp t) {
        return t == null ? null : t.toInstant();
    }

    private static LocalDate localDate(Date d) {
        return d == null ? null : d.toLocalDate();
    }

    private static Date sqlDate(LocalDate d) {
        return d == null ? null : Date.valueOf(d);
    }

    private static UUID currentStaff() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof AuditablePrincipal p) return p.auditId();
        throw new AccessDeniedException("Not authenticated");
    }
}
