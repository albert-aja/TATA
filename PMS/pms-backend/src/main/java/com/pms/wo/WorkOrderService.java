package com.pms.wo;

import com.pms.bom.BomQuery;
import com.pms.bom.BomQuery.ApprovedBom;
import com.pms.inventory.InventoryClass;
import com.pms.inventory.ReservationService;
import com.pms.inventory.ReservationService.AutoLine;
import com.pms.inventory.ReservationService.ReservationView;
import com.pms.inventory.ReservationService.ReserveResult;
import com.pms.item.ItemInfo;
import com.pms.item.ItemQuery;
import com.pms.item.UomService;
import com.pms.platform.audit.AuditService;
import com.pms.platform.audit.AuditablePrincipal;
import com.pms.platform.events.WorkOrderHeldEvent;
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
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Work orders, slices 3c-1 through 3c-3: DRAFT → RELEASED ⇄ ON_HOLD, reservations at release or on demand,
 * release on cancel/complete, and paginated listing.
 */
@Service
@Transactional
class WorkOrderService {

    private static final String VIEW = "WO_VIEW", MANAGE = "WO_MANAGE", RELEASE = "WO_RELEASE", RESERVE = "WO_RESERVE";
    private static final Set<String> MANUFACTURED_KINDS = Set.of("FINISHED_GOOD", "SEMI_FINISHED");
    private static final int CALC_SCALE = 10;

    record WorkOrderPage(List<WorkOrderSummary> items, long totalCount) { }

    private final JdbcTemplate jdbc;
    private final ItemQuery items;
    private final UomService uoms;
    private final BomQuery boms;
    private final RoutingQuery routings;
    private final ReservationService reservations;
    private final ScopeCatalog catalog;
    private final FactoryDirectory factories;
    private final WorkstationDirectory workstations;
    private final NumberingService numbering;
    private final ScopeGuard scope;
    private final AuditService audit;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    WorkOrderService(JdbcTemplate jdbc, ItemQuery items, UomService uoms, BomQuery boms, RoutingQuery routings,
                     ReservationService reservations, ScopeCatalog catalog, FactoryDirectory factories,
                     WorkstationDirectory workstations, NumberingService numbering, ScopeGuard scope, AuditService audit,
                     Clock clock, ApplicationEventPublisher events) {
        this.jdbc = jdbc;
        this.items = items;
        this.uoms = uoms;
        this.boms = boms;
        this.routings = routings;
        this.reservations = reservations;
        this.catalog = catalog;
        this.factories = factories;
        this.workstations = workstations;
        this.numbering = numbering;
        this.scope = scope;
        this.audit = audit;
        this.clock = clock;
        this.events = events;
    }

    // ------------------------------------------------------------ queries
    @Transactional(readOnly = true)
    WorkOrderPage list(String status, UUID factoryId, String q, int page, int size) {
        Set<UUID> visible = scope.current().factoryIds(VIEW);
        if (visible.isEmpty()) return new WorkOrderPage(List.of(), 0);
        int clampedSize = Math.max(1, Math.min(200, size));
        int clampedPage = Math.max(0, page);
        StringBuilder where = new StringBuilder(" where factory_id in (" + String.join(",", java.util.Collections.nCopies(visible.size(), "?")) + ")");
        List<Object> args = new ArrayList<>(visible);
        if (status != null && !status.isBlank()) {
            where.append(" and status = ?");
            args.add(parseStatus(status));
        }
        if (factoryId != null) {
            where.append(" and factory_id = ?");
            args.add(factoryId);
        }
        if (q != null && !q.isBlank()) {
            where.append(" and (no ilike ? or item_code ilike ? or item_name ilike ?)");
            String like = "%" + q.trim() + "%";
            args.add(like);
            args.add(like);
            args.add(like);
        }
        long total = jdbc.queryForObject("select count(*) from wo.work_order" + where, Long.class, args.toArray());
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(clampedSize);
        pageArgs.add((long) clampedPage * clampedSize);
        List<WorkOrderSummary> rows = jdbc.query(
                "select id, no, factory_id, item_id, item_code, item_name, planned_qty, uom, status, planned_start, priority, created_at from wo.work_order"
                        + where + " order by created_at desc, id limit ? offset ?",
                (rs, n) -> new WorkOrderSummary(rs.getObject("id", UUID.class), rs.getString("no"), rs.getObject("factory_id", UUID.class),
                        rs.getObject("item_id", UUID.class), rs.getString("item_code"), rs.getString("item_name"), rs.getBigDecimal("planned_qty"), rs.getString("uom"),
                        rs.getString("status"), localDate(rs.getDate("planned_start")), rs.getInt("priority"), rs.getTimestamp("created_at").toInstant()),
                pageArgs.toArray());
        return new WorkOrderPage(rows, total);
    }

    @Transactional(readOnly = true)
    WorkOrderResponse get(UUID id) {
        Row w = load(id, false);
        require(w, VIEW);
        return toResponse(w);
    }

    @Transactional(readOnly = true)
    ReservationService.PageResult listReservations(UUID id, int page, int size) {
        Row w = load(id, false);
        require(w, VIEW);
        return reservations.listForSource("WORK_ORDER", id, page, size);
    }

    // ------------------------------------------------------------ commands
    WorkOrderResponse create(WorkOrderRequest req) {
        return createInternal(req.factoryId(), req.itemId(), req.plannedQty(), req.uom(),
                req.plannedStart(), req.plannedEnd(), req.priority(), req.outputWarehouseId(), null);
    }

    WorkOrderResponse createFromPlanLine(UUID factoryId, UUID itemId, BigDecimal plannedQty, String uom,
                                         LocalDate plannedStart, LocalDate plannedEnd, Integer priority,
                                         UUID outputWarehouseId, UUID planLineId) {
        return createInternal(factoryId, itemId, plannedQty, uom, plannedStart, plannedEnd, priority, outputWarehouseId, planLineId);
    }

    private WorkOrderResponse createInternal(UUID factoryId, UUID itemId, BigDecimal plannedQty, String uom,
                                             LocalDate plannedStart, LocalDate plannedEnd, Integer priority,
                                             UUID outputWarehouseId, UUID planLineId) {
        requireFactory(factoryId, MANAGE);
        Checked c = validateValues(factoryId, itemId, plannedQty, uom, plannedStart, plannedEnd, outputWarehouseId);
        FactoryRef ref = factories.find(factoryId).orElseThrow(() -> new NotFoundException("Factory not found"));
        UUID id = UUID.randomUUID(), me = currentStaff();
        String no = numbering.next(ref.id(), ref.code(), "WO", ZoneId.of(ref.timezone()));
        jdbc.update("""
                insert into wo.work_order(id, no, factory_id, item_id, item_code, item_name, planned_qty, uom, planned_base_qty, planned_start, planned_end, priority,
                    output_warehouse_id, plan_line_id, created_by, updated_by) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                id, no, factoryId, c.item().id(), c.item().code(), c.item().name(), plannedQty, uom.trim().toUpperCase(), c.baseQty(),
                sqlDate(plannedStart), sqlDate(plannedEnd), priority == null ? 5 : priority, outputWarehouseId, planLineId, me, me);
        history(id, null, "DRAFT", null);
        WorkOrderResponse res = toResponse(load(id, false));
        audit.record("WORK_ORDER_CREATED", "work_order", id, factoryId, null, res);
        return res;
    }

    WorkOrderResponse reschedule(UUID id, LocalDate plannedStart, LocalDate plannedEnd, Integer priority, long version) {
        Row w = load(id, true);
        ScopeContext ctx = scope.current();
        if (!ctx.can(VIEW, w.factoryId()) && !ctx.can("PLAN_VIEW", w.factoryId())) {
            throw new NotFoundException("Work order not found");
        }
        if (!ctx.can(MANAGE, w.factoryId()) && !ctx.can("PLAN_MANAGE", w.factoryId())) {
            throw new AccessDeniedException("Missing WO_MANAGE or PLAN_MANAGE for this factory");
        }
        if (!Set.of("DRAFT", "PLANNED", "RELEASED", "IN_PROGRESS", "ON_HOLD").contains(w.status())) {
            throw new ConflictException("A work order in status " + w.status() + " cannot be rescheduled");
        }
        if (version != w.version()) {
            throw new ConflictException("The work order was changed by someone else; reload and try again");
        }
        if (plannedStart != null && plannedEnd != null && plannedEnd.isBefore(plannedStart)) {
            throw new BusinessRuleException("Planned end cannot be before planned start");
        }
        int nextPriority = priority == null ? w.priority() : priority;
        if (nextPriority < 1 || nextPriority > 9) {
            throw new BusinessRuleException("Priority must be between 1 and 9");
        }
        WorkOrderResponse before = toResponse(w);
        jdbc.update("""
                update wo.work_order
                   set planned_start = ?, planned_end = ?, priority = ?, updated_by = ?, updated_at = now(), version = version + 1
                 where id = ?""",
                sqlDate(plannedStart), sqlDate(plannedEnd), nextPriority, currentStaff(), id);
        WorkOrderResponse after = toResponse(load(id, false));
        audit.record("WORK_ORDER_RESCHEDULED", "work_order", id, w.factoryId(), before, after);
        return after;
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

    WorkOrderResponse release(UUID id, boolean reserve, UUID preferredWarehouseId) {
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
        List<AutoLine> autoLines = new ArrayList<>();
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
            UUID reqId = UUID.randomUUID();
            requirements.add(new Object[]{reqId, id, l.lineNo(), comp.id(), comp.code(), comp.name(), required, comp.baseUom(), l.issueMethod(), l.optional()});
            autoLines.add(new AutoLine(reqId, comp.id(), required));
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
        if (reserve && !autoLines.isEmpty()) {
            ReserveResult res = reservations.reserveAuto(w.factoryId(), "WORK_ORDER", id, autoLines, preferredWarehouseId, currentStaff());
            for (AutoLine al : autoLines) {
                BigDecimal got = res.reservedByLine().getOrDefault(al.sourceLineId(), BigDecimal.ZERO);
                if (got.signum() > 0) {
                    jdbc.update("update wo.wo_material_requirement set reserved_qty = ? where id = ?", got, al.sourceLineId());
                }
            }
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

    ReservationActionResponse reserve(UUID id, ReserveRequest req) {
        Row w = load(id, true);
        require(w, RESERVE);
        if (!Set.of("RELEASED", "IN_PROGRESS").contains(w.status())) {
            throw new ConflictException("Only a released or in-progress work order can reserve materials (current status: " + w.status() + ")");
        }
        List<Map<String, Object>> reqRows = jdbc.queryForList("""
                select id, line_no, component_item_id, component_code, required_qty, issued_qty, returned_qty, reserved_qty
                  from wo.wo_material_requirement where wo_id = ? order by line_no for update""", id);
        Map<Integer, Map<String, Object>> byLine = new HashMap<>();
        Map<UUID, Integer> lineNoById = new HashMap<>();
        for (Map<String, Object> r : reqRows) {
            byLine.put((Integer) r.get("line_no"), r);
            lineNoById.put((UUID) r.get("id"), (Integer) r.get("line_no"));
        }

        List<ReservationView> created = new ArrayList<>();
        List<ShortageEntry> shortages = new ArrayList<>();
        if (req == null || req.lines() == null || req.lines().isEmpty()) {
            List<AutoLine> autoLines = new ArrayList<>();
            for (Map<String, Object> r : reqRows) {
                BigDecimal netIssued = ((BigDecimal) r.get("issued_qty")).subtract((BigDecimal) r.get("returned_qty")).max(BigDecimal.ZERO);
                BigDecimal reserved = (BigDecimal) r.get("reserved_qty");
                BigDecimal need = ((BigDecimal) r.get("required_qty")).subtract(netIssued).subtract(reserved);
                if (need.signum() > 0) {
                    autoLines.add(new AutoLine((UUID) r.get("id"), (UUID) r.get("component_item_id"), need));
                }
            }
            if (!autoLines.isEmpty()) {
                ReserveResult result = reservations.reserveAuto(w.factoryId(), "WORK_ORDER", id, autoLines,
                        req == null ? null : req.warehouseId(), currentStaff());
                created.addAll(result.reservations());
                for (AutoLine al : autoLines) {
                    BigDecimal added = result.reservedByLine().getOrDefault(al.sourceLineId(), BigDecimal.ZERO);
                    if (added.signum() > 0) {
                        jdbc.update("update wo.wo_material_requirement set reserved_qty = reserved_qty + ? where id = ?", added, al.sourceLineId());
                    }
                }
                for (ReservationService.Shortage s : result.shortages()) {
                    shortages.add(new ShortageEntry(lineNoById.getOrDefault(s.sourceLineId(), 0), s.itemId(), s.itemCode(),
                            s.requestedQty(), s.reservedQty(), s.shortQty()));
                }
            }
        } else {
            if (req.warehouseId() == null) {
                throw new BusinessRuleException("A warehouse is required when reserving explicit lines");
            }
            List<ReserveLineRequest> sorted = new ArrayList<>(req.lines());
            Comparator<UUID> nullsFirst = Comparator.nullsFirst(Comparator.<UUID>naturalOrder());
            sorted.sort(Comparator.comparing(ReserveLineRequest::lineNo)
                    .thenComparing(ReserveLineRequest::binId, nullsFirst)
                    .thenComparing(ReserveLineRequest::lotId, nullsFirst));
            for (ReserveLineRequest l : sorted) {
                if (l.qty() == null || l.qty().signum() <= 0) {
                    throw new BusinessRuleException("Line " + l.lineNo() + ": quantity must be greater than zero");
                }
                Map<String, Object> r = byLine.get(l.lineNo());
                if (r == null) {
                    throw new BusinessRuleException("Line " + l.lineNo() + ": the work order has no material requirement " + l.lineNo());
                }
                UUID reqId = (UUID) r.get("id");
                BigDecimal required = (BigDecimal) r.get("required_qty");
                BigDecimal netIssued = ((BigDecimal) r.get("issued_qty")).subtract((BigDecimal) r.get("returned_qty")).max(BigDecimal.ZERO);
                BigDecimal alreadyReserved = (BigDecimal) r.get("reserved_qty");
                BigDecimal maxMore = required.subtract(netIssued).subtract(alreadyReserved).max(BigDecimal.ZERO);
                if (l.qty().compareTo(maxMore) > 0) {
                    throw new BusinessRuleException("Line " + l.lineNo() + ": reserving " + l.qty().stripTrailingZeros().toPlainString()
                            + " would exceed remaining unreserved requirement (" + maxMore.stripTrailingZeros().toPlainString() + ")");
                }
                ReservationView view = reservations.reserveExplicit(w.factoryId(), req.warehouseId(), l.binId(),
                        (UUID) r.get("component_item_id"), l.lotId(), InventoryClass.RAW, l.qty(),
                        "WORK_ORDER", id, reqId, currentStaff());
                created.add(view);
                r.put("reserved_qty", alreadyReserved.add(l.qty()));
                jdbc.update("update wo.wo_material_requirement set reserved_qty = reserved_qty + ? where id = ?", l.qty(), reqId);
            }
        }
        WorkOrderResponse wo = toResponse(load(id, false));
        audit.record("WORK_ORDER_RESERVED", "work_order", id, w.factoryId(), null, Map.of("count", created.size()));
        return new ReservationActionResponse(wo, created, shortages);
    }

    WorkOrderResponse releaseReservations(UUID id, String reason) {
        Row w = load(id, true);
        require(w, RESERVE);
        if (Set.of("COMPLETED", "CLOSED", "CANCELLED").contains(w.status())) {
            throw new ConflictException("Reservations cannot be changed for a " + w.status() + " work order");
        }
        String r = reason == null || reason.isBlank() ? "MANUAL_RELEASE" : reason.trim();
        int count = reservations.releaseAllForSource("WORK_ORDER", id, r, currentStaff());
        jdbc.update("update wo.wo_material_requirement set reserved_qty = 0 where wo_id = ?", id);
        WorkOrderResponse wo = toResponse(load(id, false));
        audit.record("WORK_ORDER_RESERVATIONS_RELEASED", "work_order", id, w.factoryId(), null, Map.of("released", count, "reason", r));
        return wo;
    }

    WorkOrderResponse hold(UUID id, String reason) {
        Row w = load(id, true);
        require(w, MANAGE);
        if (!Set.of("RELEASED", "IN_PROGRESS").contains(w.status())) {
            throw new ConflictException("Only a released or in-progress work order can be put on hold (current status: " + w.status() + ")");
        }
        WorkOrderResponse res = transition(w, "ON_HOLD", reason.trim(), "WORK_ORDER_HELD");
        events.publishEvent(new WorkOrderHeldEvent(id, w.no(), w.factoryId(), w.itemCode(), reason.trim(), currentStaff()));
        return res;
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
        reservations.releaseAllForSource("WORK_ORDER", id, "WORK_ORDER_CANCELLED", currentStaff());
        jdbc.update("update wo.wo_material_requirement set reserved_qty = 0 where wo_id = ?", id);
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
        return validateValues(req.factoryId(), req.itemId(), req.plannedQty(), req.uom(), req.plannedStart(), req.plannedEnd(), req.outputWarehouseId());
    }

    private Checked validateValues(UUID factoryId, UUID itemId, BigDecimal plannedQty, String uom,
                                   LocalDate plannedStart, LocalDate plannedEnd, UUID outputWarehouseId) {
        if (plannedQty.signum() <= 0) throw new BusinessRuleException("Planned quantity must be greater than zero");
        if (plannedStart != null && plannedEnd != null && plannedEnd.isBefore(plannedStart)) {
            throw new BusinessRuleException("Planned end cannot be before planned start");
        }
        ItemInfo item = items.find(itemId).orElseThrow(() -> new BusinessRuleException("Item not found"));
        if (!item.active()) throw new BusinessRuleException("Item " + item.code() + " is inactive");
        if (!MANUFACTURED_KINDS.contains(item.kind())) {
            throw new BusinessRuleException("Item " + item.code() + " is " + item.kind() + "; only finished or semi-finished goods can be produced");
        }
        if (!items.isActiveInFactory(item.id(), factoryId)) throw new BusinessRuleException("Item " + item.code() + " is not active in this factory");
        BigDecimal base;
        try {
            base = uoms.convert(item.id(), plannedQty, uom.trim().toUpperCase(), item.baseUom(), 4);
        } catch (BusinessRuleException e) {
            throw new BusinessRuleException("Unit " + uom.toUpperCase() + " cannot be converted to the item's base unit " + item.baseUom());
        }
        if (base.signum() <= 0) throw new BusinessRuleException("Planned quantity is too small to express in " + item.baseUom());
        if (outputWarehouseId != null) {
            UUID wf = catalog.factoryOfWarehouse(outputWarehouseId).orElseThrow(() -> new BusinessRuleException("Output warehouse not found"));
            if (!wf.equals(factoryId)) throw new BusinessRuleException("The output warehouse belongs to another factory");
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
                       String status, LocalDate plannedStart, LocalDate plannedEnd, int priority, UUID outputWarehouseId, UUID planLineId, UUID bomVersionId, UUID routingVersionId,
                       UUID releasedBy, Instant releasedAt, String statusReason, UUID createdBy, Instant createdAt, long version, BigDecimal completedBaseQty, Instant actualStart, Instant actualEnd) { }

    private Row load(UUID id, boolean lock) {
        try {
            return jdbc.queryForObject("select * from wo.work_order where id = ?" + (lock ? " for update" : ""), (rs, n) -> {
                Timestamp released = rs.getTimestamp("released_at");
                return new Row(rs.getObject("id", UUID.class), rs.getString("no"), rs.getObject("factory_id", UUID.class), rs.getObject("item_id", UUID.class),
                        rs.getString("item_code"), rs.getString("item_name"), rs.getBigDecimal("planned_qty"), rs.getString("uom"), rs.getBigDecimal("planned_base_qty"),
                        rs.getString("status"), localDate(rs.getDate("planned_start")), localDate(rs.getDate("planned_end")), rs.getInt("priority"),
                        rs.getObject("output_warehouse_id", UUID.class), rs.getObject("plan_line_id", UUID.class), rs.getObject("bom_version_id", UUID.class), rs.getObject("routing_version_id", UUID.class),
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
                select line_no, component_item_id, component_code, component_name, required_qty, uom, issue_method, is_optional,
                       reserved_qty, issued_qty, consumed_qty, returned_qty, scrapped_qty
                  from wo.wo_material_requirement where wo_id = ? order by line_no""",
                (rs, n) -> new WoRequirementResponse(rs.getInt("line_no"), rs.getObject("component_item_id", UUID.class), rs.getString("component_code"),
                        rs.getString("component_name"), rs.getBigDecimal("required_qty"), rs.getString("uom"), rs.getString("issue_method"), rs.getBoolean("is_optional"),
                        rs.getBigDecimal("reserved_qty"), rs.getBigDecimal("issued_qty"), rs.getBigDecimal("consumed_qty"), rs.getBigDecimal("returned_qty"),
                        rs.getBigDecimal("scrapped_qty")), w.id());
        List<StatusHistoryEntry> hist = jdbc.query("select from_status, to_status, reason, changed_by, changed_at from wo.wo_status_history where wo_id = ? order by changed_at, id",
                (rs, n) -> new StatusHistoryEntry(rs.getString("from_status"), rs.getString("to_status"), rs.getString("reason"), rs.getObject("changed_by", UUID.class),
                        rs.getTimestamp("changed_at").toInstant()), w.id());
        return new WorkOrderResponse(w.id(), w.no(), w.factoryId(), w.itemId(), w.itemCode(), w.itemName(), w.plannedQty(), w.uom(), w.plannedBaseQty(), w.status(),
                w.plannedStart(), w.plannedEnd(), w.priority(), w.outputWarehouseId(), w.planLineId(), w.bomVersionId(), w.routingVersionId(), w.releasedBy(), w.releasedAt(),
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
