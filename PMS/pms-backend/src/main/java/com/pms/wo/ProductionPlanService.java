package com.pms.wo;

import com.pms.bom.BomQuery;
import com.pms.bom.BomQuery.ApprovedBom;
import com.pms.inventory.InventoryClass;
import com.pms.inventory.StockAvailabilityQuery;
import com.pms.inventory.StockAvailabilityQuery.ItemAvailability;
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
import com.pms.platform.scope.ShiftDirectory;
import com.pms.platform.scope.WorkstationDirectory;
import com.pms.platform.scope.WorkstationDirectory.WorkstationRef;
import com.pms.platform.web.BusinessRuleException;
import com.pms.platform.web.ConflictException;
import com.pms.platform.web.NotFoundException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Manual production plans, BOM material readiness checks against available stock,
 * work order generation, and basic workstation schedule/load views.
 */
@Service
@Transactional
class ProductionPlanService {

    private static final String VIEW = "PLAN_VIEW";
    private static final String MANAGE = "PLAN_MANAGE";
    private static final String WO_MANAGE = "WO_MANAGE";
    private static final Set<String> MANUFACTURED_KINDS = Set.of("FINISHED_GOOD", "SEMI_FINISHED");
    private static final int CALC_SCALE = 10;

    record PlanPage(List<ProductionPlanSummary> items, long totalCount) { }

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;
    private final WorkOrderService workOrders;
    private final StockAvailabilityQuery availability;
    private final ItemQuery items;
    private final UomService uoms;
    private final BomQuery boms;
    private final ScopeCatalog catalog;
    private final FactoryDirectory factories;
    private final WorkstationDirectory workstations;
    private final ShiftDirectory shifts;
    private final NumberingService numbering;
    private final ScopeGuard scope;
    private final AuditService audit;
    private final Clock clock;

    ProductionPlanService(JdbcTemplate jdbc,
                          NamedParameterJdbcTemplate named,
                          WorkOrderService workOrders,
                          StockAvailabilityQuery availability,
                          ItemQuery items,
                          UomService uoms,
                          BomQuery boms,
                          ScopeCatalog catalog,
                          FactoryDirectory factories,
                          WorkstationDirectory workstations,
                          ShiftDirectory shifts,
                          NumberingService numbering,
                          ScopeGuard scope,
                          AuditService audit,
                          Clock clock) {
        this.jdbc = jdbc;
        this.named = named;
        this.workOrders = workOrders;
        this.availability = availability;
        this.items = items;
        this.uoms = uoms;
        this.boms = boms;
        this.catalog = catalog;
        this.factories = factories;
        this.workstations = workstations;
        this.shifts = shifts;
        this.numbering = numbering;
        this.scope = scope;
        this.audit = audit;
        this.clock = clock;
    }

    // ------------------------------------------------------------ Queries
    @Transactional(readOnly = true)
    PlanPage list(UUID factoryId, String status, LocalDate from, LocalDate to, int page, int size) {
        Set<UUID> visible = scope.current().factoryIds(VIEW);
        if (visible.isEmpty()) {
            return new PlanPage(List.of(), 0);
        }
        if (factoryId != null && !visible.contains(factoryId)) {
            throw new NotFoundException("Factory not found");
        }
        int clampedSize = Math.max(1, Math.min(200, size));
        int clampedPage = Math.max(0, page);
        StringBuilder where = new StringBuilder(" where p.factory_id in (:visible)");
        MapSqlParameterSource params = new MapSqlParameterSource("visible", visible);
        if (factoryId != null) {
            where.append(" and p.factory_id = :factoryId");
            params.addValue("factoryId", factoryId);
        }
        if (status != null && !status.isBlank()) {
            where.append(" and p.status = :status");
            params.addValue("status", ProductionPlanValidation.parseStatus(status));
        }
        if (from != null) {
            where.append(" and p.period_to >= :fromDate");
            params.addValue("fromDate", Date.valueOf(from));
        }
        if (to != null) {
            where.append(" and p.period_from <= :toDate");
            params.addValue("toDate", Date.valueOf(to));
        }
        Long total = named.queryForObject("select count(*) from wo.production_plan p" + where, params, Long.class);
        params.addValue("limit", clampedSize).addValue("offset", (long) clampedPage * clampedSize);
        List<ProductionPlanSummary> rows = named.query("""
                select p.id, p.no, p.factory_id, p.name, p.period_from, p.period_to, p.status, p.created_at,
                       (select count(*) from wo.plan_line l where l.plan_id = p.id) as line_count
                  from wo.production_plan p""" + where + " order by p.period_from desc, p.created_at desc, p.id limit :limit offset :offset",
                params,
                (rs, n) -> new ProductionPlanSummary(
                        rs.getObject("id", UUID.class),
                        rs.getString("no"),
                        rs.getObject("factory_id", UUID.class),
                        rs.getString("name"),
                        rs.getDate("period_from").toLocalDate(),
                        rs.getDate("period_to").toLocalDate(),
                        rs.getString("status"),
                        rs.getInt("line_count"),
                        rs.getTimestamp("created_at").toInstant()));
        return new PlanPage(rows, total == null ? 0L : total);
    }

    @Transactional(readOnly = true)
    ProductionPlanResponse get(UUID id) {
        PlanRow p = load(id, false);
        requirePlan(p, VIEW);
        return toResponse(p);
    }

    @Transactional(readOnly = true)
    PlanReadinessResponse readiness(UUID id) {
        PlanRow p = load(id, false);
        requirePlan(p, VIEW);
        List<LineRow> lines = loadLines(id);
        Map<UUID, List<PlanLineWorkOrderRef>> wosByLine = loadWorkOrdersByLine(lines);

        Map<UUID, BigDecimal> grossRequiredByComponent = new LinkedHashMap<>();
        Map<UUID, ItemInfo> componentInfoCache = new HashMap<>();
        Set<String> missingBomItemCodes = new LinkedHashSet<>();

        for (LineRow line : lines) {
            BigDecimal converted = sumNonCancelledBase(wosByLine.getOrDefault(line.id(), List.of()));
            BigDecimal qtyBase = "DRAFT".equals(p.status())
                    ? line.plannedBaseQty()
                    : ProductionPlanValidation.remainingQty(line.plannedBaseQty(), converted);
            if (qtyBase.signum() <= 0) {
                continue;
            }
            Optional<ApprovedBom> optBom = boms.currentApproved(line.itemId());
            if (optBom.isEmpty()) {
                missingBomItemCodes.add(line.itemCode());
                continue;
            }
            ApprovedBom bom = optBom.get();
            BigDecimal inBomBase = uoms.convert(line.itemId(), qtyBase, line.baseUom(), bom.baseUom(), CALC_SCALE);
            BigDecimal scale = inBomBase.divide(bom.baseQty(), CALC_SCALE, RoundingMode.HALF_UP);
            BigDecimal yield = bom.yieldPct().divide(BigDecimal.valueOf(100), CALC_SCALE, RoundingMode.HALF_UP);
            for (BomQuery.Line bl : bom.lines()) {
                ItemInfo comp = componentInfoCache.computeIfAbsent(bl.componentItemId(),
                        cid -> items.find(cid).orElseThrow(() -> new BusinessRuleException("BOM component not found")));
                BigDecimal factor = uoms.factor(comp.id(), bl.uom(), comp.baseUom());
                BigDecimal keep = BigDecimal.ONE.subtract(bl.scrapPct().divide(BigDecimal.valueOf(100), CALC_SCALE, RoundingMode.HALF_UP));
                BigDecimal required = bl.qtyPerBase().multiply(factor).multiply(scale)
                        .divide(yield, CALC_SCALE, RoundingMode.HALF_UP)
                        .divide(keep, CALC_SCALE, RoundingMode.HALF_UP)
                        .setScale(4, RoundingMode.HALF_UP);
                if (required.signum() <= 0) {
                    required = new BigDecimal("0.0001");
                }
                grossRequiredByComponent.merge(comp.id(), required, BigDecimal::add);
            }
        }

        Map<UUID, ItemAvailability> availMap = grossRequiredByComponent.isEmpty()
                ? Map.of()
                : availability.factoryAvailability(
                        p.factoryId(),
                        grossRequiredByComponent.keySet(),
                        Set.of(InventoryClass.RAW, InventoryClass.PACKAGING, InventoryClass.FG));

        List<ComponentReadinessRow> rows = new ArrayList<>();
        boolean anyShortage = false;
        for (Map.Entry<UUID, BigDecimal> entry : grossRequiredByComponent.entrySet()) {
            ItemInfo comp = componentInfoCache.get(entry.getKey());
            BigDecimal grossReq = entry.getValue().setScale(4, RoundingMode.HALF_UP);
            ItemAvailability av = availMap.get(comp.id());
            BigDecimal onHand = av == null ? BigDecimal.ZERO : av.onHandBase();
            BigDecimal reserved = av == null ? BigDecimal.ZERO : av.reservedBase();
            BigDecimal available = av == null ? BigDecimal.ZERO : av.availableBase();
            BigDecimal shortage = grossReq.subtract(available).max(BigDecimal.ZERO);
            if (shortage.signum() > 0) {
                anyShortage = true;
            }
            rows.add(new ComponentReadinessRow(
                    comp.id(), comp.code(), comp.name(), comp.baseUom(),
                    grossReq, onHand, reserved, available, shortage));
        }
        rows.sort(Comparator.comparing(ComponentReadinessRow::componentCode));
        boolean ready = !anyShortage && missingBomItemCodes.isEmpty();
        return new PlanReadinessResponse(p.id(), p.no(), p.status(), ready, List.copyOf(missingBomItemCodes), rows);
    }

    @Transactional(readOnly = true)
    ScheduleViewResponse schedule(UUID factoryId, LocalDate from, LocalDate to, UUID workstationId) {
        if (factoryId == null) {
            throw new BusinessRuleException("Factory id is required");
        }
        requireFactory(factoryId, VIEW);
        FactoryRef f = factories.find(factoryId).orElseThrow(() -> new NotFoundException("Factory not found"));
        LocalDate effectiveFrom = from != null ? from : LocalDate.now(clock.withZone(ZoneId.of(f.timezone())));
        LocalDate effectiveTo = to != null ? to : effectiveFrom.plusDays(14);
        ProductionPlanValidation.validateScheduleHorizon(effectiveFrom, effectiveTo);

        List<ScheduledWorkOrderHeader> wos = jdbc.query("""
                select id, no, item_id, item_code, item_name, planned_qty, uom, status, planned_start, planned_end, priority, version
                  from wo.work_order
                 where factory_id = ?
                   and status in ('DRAFT', 'PLANNED', 'RELEASED', 'IN_PROGRESS', 'ON_HOLD')
                   and ((planned_start is null and planned_end is null)
                        or ((planned_start is null or planned_start <= ?) and (planned_end is null or planned_end >= ?)))
                 order by coalesce(planned_start, date '9999-12-31'), priority, no""",
                (rs, n) -> new ScheduledWorkOrderHeader(
                        rs.getObject("id", UUID.class),
                        rs.getString("no"),
                        rs.getObject("item_id", UUID.class),
                        rs.getString("item_code"),
                        rs.getString("item_name"),
                        rs.getBigDecimal("planned_qty"),
                        rs.getString("uom"),
                        rs.getString("status"),
                        localDate(rs.getDate("planned_start")),
                        localDate(rs.getDate("planned_end")),
                        rs.getInt("priority"),
                        rs.getLong("version")),
                factoryId, Date.valueOf(effectiveTo), Date.valueOf(effectiveFrom));

        Map<UUID, List<ScheduledOperationItem>> opsByWo = loadOperationsByWo(wos);
        List<ScheduledWorkOrderItem> filteredWos = new ArrayList<>();
        Map<UUID, BigDecimal> scheduledMinutesByWs = new HashMap<>();
        Map<UUID, Integer> opCountByWs = new HashMap<>();

        for (ScheduledWorkOrderHeader wo : wos) {
            List<ScheduledOperationItem> ops = opsByWo.getOrDefault(wo.id(), List.of());
            if (workstationId != null && ops.stream().noneMatch(op -> workstationId.equals(op.workstationId()))) {
                continue;
            }
            BigDecimal woTotalMinutes = BigDecimal.ZERO;
            for (ScheduledOperationItem op : ops) {
                if (!"SKIPPED".equals(op.status())) {
                    woTotalMinutes = woTotalMinutes.add(op.plannedMinutes());
                }
                if (op.workstationId() != null && Set.of("PENDING", "IN_PROGRESS").contains(op.status())) {
                    scheduledMinutesByWs.merge(op.workstationId(), op.plannedMinutes(), BigDecimal::add);
                    opCountByWs.merge(op.workstationId(), 1, Integer::sum);
                }
            }
            filteredWos.add(new ScheduledWorkOrderItem(
                    wo.id(), wo.no(), wo.itemId(), wo.itemCode(), wo.itemName(),
                    wo.plannedQty(), wo.uom(), wo.status(),
                    wo.plannedStart(), wo.plannedEnd(), wo.priority(), wo.version(),
                    woTotalMinutes.setScale(2, RoundingMode.HALF_UP), ops));
        }

        Map<UUID, Integer> availableMinutesByWs = shifts.plannedMinutesByWorkstation(factoryId, effectiveFrom, effectiveTo);
        List<WorkstationLoadSummary> loads = new ArrayList<>();
        for (WorkstationRef ws : workstations.workstationsOfFactory(factoryId)) {
            if (!ws.active()) {
                continue;
            }
            if (workstationId != null && !workstationId.equals(ws.id())) {
                continue;
            }
            BigDecimal scheduledMin = scheduledMinutesByWs.getOrDefault(ws.id(), BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
            int availableMin = availableMinutesByWs.getOrDefault(ws.id(), 0);
            BigDecimal utilPct = ProductionPlanValidation.computeUtilizationPct(scheduledMin, availableMin);
            boolean overloaded = availableMin > 0 && scheduledMin.compareTo(BigDecimal.valueOf(availableMin)) > 0;
            loads.add(new WorkstationLoadSummary(
                    ws.id(), ws.code(), ws.name(), ws.type(),
                    opCountByWs.getOrDefault(ws.id(), 0),
                    scheduledMin, availableMin, utilPct, overloaded));
        }
        return new ScheduleViewResponse(factoryId, effectiveFrom, effectiveTo, loads, filteredWos);
    }

    // ------------------------------------------------------------ Commands
    ProductionPlanResponse create(ProductionPlanRequest req) {
        requireFactory(req.factoryId(), MANAGE);
        List<CheckedLine> checkedLines = validatePlan(req.factoryId(), req.periodFrom(), req.periodTo(), req.lines());
        FactoryRef ref = factories.find(req.factoryId()).orElseThrow(() -> new NotFoundException("Factory not found"));
        UUID id = UUID.randomUUID();
        UUID me = currentStaff();
        String no = numbering.next(ref.id(), ref.code(), "PP", ZoneId.of(ref.timezone()));

        jdbc.update("""
                insert into wo.production_plan(id, no, factory_id, name, period_from, period_to, status, notes, created_by, updated_by)
                values (?, ?, ?, ?, ?, ?, 'DRAFT', ?, ?, ?)""",
                id, no, req.factoryId(), req.name().trim(), Date.valueOf(req.periodFrom()), Date.valueOf(req.periodTo()),
                blankToNull(req.notes()), me, me);
        insertLines(id, checkedLines);

        ProductionPlanResponse res = toResponse(load(id, false));
        audit.record("PRODUCTION_PLAN_CREATED", "production_plan", id, req.factoryId(), null, res);
        return res;
    }

    ProductionPlanResponse update(UUID id, ProductionPlanRequest req) {
        PlanRow p = load(id, true);
        requirePlan(p, MANAGE);
        ProductionPlanValidation.requireStatus(p.status(), Set.of("DRAFT"), "Only a draft production plan can be edited");
        if (!req.factoryId().equals(p.factoryId())) {
            throw new BusinessRuleException("The factory of a production plan cannot change");
        }
        if (req.version() == null || req.version() != p.version()) {
            throw new ConflictException("The production plan was changed by someone else; reload and try again");
        }
        List<CheckedLine> checkedLines = validatePlan(p.factoryId(), req.periodFrom(), req.periodTo(), req.lines());
        ProductionPlanResponse before = toResponse(p);

        jdbc.update("""
                update wo.production_plan
                   set name = ?, period_from = ?, period_to = ?, notes = ?, updated_by = ?, updated_at = now(), version = version + 1
                 where id = ?""",
                req.name().trim(), Date.valueOf(req.periodFrom()), Date.valueOf(req.periodTo()),
                blankToNull(req.notes()), currentStaff(), id);
        jdbc.update("delete from wo.plan_line where plan_id = ?", id);
        insertLines(id, checkedLines);

        ProductionPlanResponse after = toResponse(load(id, false));
        audit.record("PRODUCTION_PLAN_UPDATED", "production_plan", id, p.factoryId(), before, after);
        return after;
    }

    ProductionPlanResponse confirm(UUID id) {
        PlanRow p = load(id, true);
        requirePlan(p, MANAGE);
        ProductionPlanValidation.requireStatus(p.status(), Set.of("DRAFT"), "Only a draft production plan can be confirmed");
        UUID me = currentStaff();
        jdbc.update("""
                update wo.production_plan
                   set status = 'CONFIRMED', confirmed_by = ?, confirmed_at = now(), updated_by = ?, updated_at = now(), version = version + 1
                 where id = ?""",
                me, me, id);
        ProductionPlanResponse res = toResponse(load(id, false));
        audit.record("PRODUCTION_PLAN_CONFIRMED", "production_plan", id, p.factoryId(), null, res);
        return res;
    }

    GenerateWorkOrdersResponse generateWorkOrders(UUID id, GenerateWorkOrdersRequest req) {
        PlanRow p = load(id, true);
        requirePlan(p, MANAGE);
        requireFactory(p.factoryId(), WO_MANAGE);
        ProductionPlanValidation.requireStatus(p.status(), Set.of("CONFIRMED"), "Only a confirmed production plan can generate work orders");

        List<LineRow> allLines = loadLines(id);
        Map<UUID, LineRow> byId = new LinkedHashMap<>();
        for (LineRow l : allLines) {
            byId.put(l.id(), l);
        }

        List<LineRow> targets;
        boolean explicitSelection = req != null && req.lineIds() != null && !req.lineIds().isEmpty();
        if (explicitSelection) {
            Set<UUID> seen = new LinkedHashSet<>();
            targets = new ArrayList<>();
            for (UUID lineId : req.lineIds()) {
                LineRow line = byId.get(lineId);
                if (line == null) {
                    throw new BusinessRuleException("Plan line " + lineId + " does not belong to this production plan");
                }
                if (seen.add(lineId)) {
                    targets.add(line);
                }
            }
        } else {
            targets = allLines;
        }

        Map<UUID, List<PlanLineWorkOrderRef>> wosByLine = loadWorkOrdersByLine(allLines);
        LocalDate defaultStart = req == null ? null : req.defaultPlannedStart();
        List<WorkOrderSummary> created = new ArrayList<>();

        for (LineRow line : targets) {
            BigDecimal convertedBase = sumNonCancelledBase(wosByLine.getOrDefault(line.id(), List.of()));
            BigDecimal remainingBase = ProductionPlanValidation.remainingQty(line.plannedBaseQty(), convertedBase);
            if (remainingBase.signum() <= 0) {
                continue;
            }
            BigDecimal woQty;
            String woUom;
            if (convertedBase.signum() == 0) {
                woQty = line.plannedQty();
                woUom = line.uom();
            } else {
                BigDecimal inLineUom = uoms.convert(line.itemId(), remainingBase, line.baseUom(), line.uom(), 4);
                if (inLineUom.signum() > 0) {
                    woQty = inLineUom;
                    woUom = line.uom();
                } else {
                    woQty = remainingBase;
                    woUom = line.baseUom();
                }
            }
            LocalDate startBase = defaultStart != null ? defaultStart : p.periodFrom();
            LocalDate plannedStart = startBase.isAfter(line.dueDate()) ? line.dueDate() : startBase;
            WorkOrderResponse wo = workOrders.createFromPlanLine(
                    p.factoryId(), line.itemId(), woQty, woUom,
                    plannedStart, line.dueDate(), line.priority(), line.outputWarehouseId(), line.id());
            created.add(new WorkOrderSummary(
                    wo.id(), wo.no(), wo.factoryId(), wo.itemId(), wo.itemCode(), wo.itemName(),
                    wo.plannedQty(), wo.uom(), wo.status(), wo.plannedStart(), wo.priority(), wo.createdAt()));
        }

        if (explicitSelection && created.isEmpty()) {
            throw new ConflictException("Selected plan line(s) are already fully covered by work orders");
        }

        ProductionPlanResponse refreshed = toResponse(load(id, false));
        audit.record("PRODUCTION_PLAN_WOS_GENERATED", "production_plan", id, p.factoryId(), null, Map.of("createdCount", created.size()));
        return new GenerateWorkOrdersResponse(refreshed, created);
    }

    ProductionPlanResponse close(UUID id) {
        PlanRow p = load(id, true);
        requirePlan(p, MANAGE);
        ProductionPlanValidation.requireStatus(p.status(), Set.of("CONFIRMED"), "Only a confirmed production plan can be closed");
        UUID me = currentStaff();
        jdbc.update("""
                update wo.production_plan
                   set status = 'CLOSED', closed_by = ?, closed_at = now(), updated_by = ?, updated_at = now(), version = version + 1
                 where id = ?""",
                me, me, id);
        ProductionPlanResponse res = toResponse(load(id, false));
        audit.record("PRODUCTION_PLAN_CLOSED", "production_plan", id, p.factoryId(), null, res);
        return res;
    }

    ProductionPlanResponse cancel(UUID id, String reason) {
        PlanRow p = load(id, true);
        requirePlan(p, MANAGE);
        ProductionPlanValidation.requireStatus(p.status(), Set.of("DRAFT", "CONFIRMED"), "A production plan that is " + p.status() + " cannot be cancelled");
        Integer linkedCount = jdbc.queryForObject("""
                select count(*)
                  from wo.work_order w
                  join wo.plan_line l on l.id = w.plan_line_id
                 where l.plan_id = ? and w.status <> 'CANCELLED'""",
                Integer.class, id);
        if (linkedCount != null && linkedCount > 0) {
            throw new ConflictException("Cannot cancel a plan with active work orders; cancel the work orders first");
        }
        jdbc.update("""
                update wo.production_plan
                   set status = 'CANCELLED', status_reason = ?, updated_by = ?, updated_at = now(), version = version + 1
                 where id = ?""",
                reason.trim(), currentStaff(), id);
        ProductionPlanResponse res = toResponse(load(id, false));
        audit.record("PRODUCTION_PLAN_CANCELLED", "production_plan", id, p.factoryId(), null, res);
        return res;
    }

    WorkOrderResponse rescheduleWorkOrder(UUID woId, RescheduleWorkOrderRequest req) {
        return workOrders.reschedule(woId, req.plannedStart(), req.plannedEnd(), req.priority(), req.version());
    }

    // ------------------------------------------------------------ Validation & Persistence
    private record CheckedLine(int lineNo, ItemInfo item, BigDecimal plannedQty, String uom, BigDecimal plannedBaseQty,
                               LocalDate dueDate, int priority, String source, String sourceRef, UUID outputWarehouseId, String notes) { }

    private List<CheckedLine> validatePlan(UUID factoryId, LocalDate from, LocalDate to, List<PlanLineInput> inputs) {
        ProductionPlanValidation.validatePeriod(from, to);
        if (inputs == null || inputs.isEmpty()) {
            throw new BusinessRuleException("At least one plan line is required");
        }
        List<CheckedLine> checked = new ArrayList<>(inputs.size());
        int lineNo = 1;
        for (PlanLineInput in : inputs) {
            String prefix = "Line " + lineNo + ": ";
            if (in.plannedQty() == null || in.plannedQty().signum() <= 0) {
                throw new BusinessRuleException(prefix + "planned quantity must be greater than zero");
            }
            ProductionPlanValidation.validateLineDueDate(in.dueDate(), from, to);
            ItemInfo item = items.find(in.itemId()).orElseThrow(() -> new BusinessRuleException(prefix + "item not found"));
            if (!item.active()) {
                throw new BusinessRuleException(prefix + "item " + item.code() + " is inactive");
            }
            if (!MANUFACTURED_KINDS.contains(item.kind())) {
                throw new BusinessRuleException(prefix + "item " + item.code() + " is " + item.kind() + "; only finished or semi-finished goods can be planned");
            }
            if (!items.isActiveInFactory(item.id(), factoryId)) {
                throw new BusinessRuleException(prefix + "item " + item.code() + " is not active in this factory");
            }
            String uom = in.uom().trim().toUpperCase();
            BigDecimal baseQty;
            try {
                baseQty = uoms.convert(item.id(), in.plannedQty(), uom, item.baseUom(), 4);
            } catch (BusinessRuleException e) {
                throw new BusinessRuleException(prefix + "unit " + uom + " cannot be converted to " + item.baseUom());
            }
            if (baseQty.signum() <= 0) {
                throw new BusinessRuleException(prefix + "planned quantity is too small to express in " + item.baseUom());
            }
            if (in.outputWarehouseId() != null) {
                UUID wf = catalog.factoryOfWarehouse(in.outputWarehouseId())
                        .orElseThrow(() -> new BusinessRuleException(prefix + "output warehouse not found"));
                if (!wf.equals(factoryId)) {
                    throw new BusinessRuleException(prefix + "output warehouse belongs to another factory");
                }
            }
            int priority = in.priority() == null ? 5 : in.priority();
            if (priority < 1 || priority > 9) {
                throw new BusinessRuleException(prefix + "priority must be between 1 and 9");
            }
            String source = ProductionPlanValidation.parseSource(in.source());
            checked.add(new CheckedLine(lineNo, item, in.plannedQty(), uom, baseQty, in.dueDate(), priority, source,
                    blankToNull(in.sourceRef()), in.outputWarehouseId(), blankToNull(in.notes())));
            lineNo++;
        }
        return checked;
    }

    private void insertLines(UUID planId, List<CheckedLine> lines) {
        for (CheckedLine l : lines) {
            jdbc.update("""
                    insert into wo.plan_line(plan_id, line_no, item_id, item_code, item_name, base_uom, planned_qty, uom, planned_base_qty,
                        due_date, priority, source, source_ref, output_warehouse_id, notes)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                    planId, l.lineNo(), l.item().id(), l.item().code(), l.item().name(), l.item().baseUom(),
                    l.plannedQty(), l.uom(), l.plannedBaseQty(), Date.valueOf(l.dueDate()), l.priority(),
                    l.source(), l.sourceRef(), l.outputWarehouseId(), l.notes());
        }
    }

    private record PlanRow(UUID id, String no, UUID factoryId, String name, LocalDate periodFrom, LocalDate periodTo,
                           String status, String notes, UUID confirmedBy, Instant confirmedAt, UUID closedBy, Instant closedAt,
                           String statusReason, UUID createdBy, Instant createdAt, long version) { }

    private record LineRow(UUID id, UUID planId, int lineNo, UUID itemId, String itemCode, String itemName, String baseUom,
                           BigDecimal plannedQty, String uom, BigDecimal plannedBaseQty, LocalDate dueDate, int priority,
                           String source, String sourceRef, UUID outputWarehouseId, String notes) { }

    private record ScheduledWorkOrderHeader(UUID id, String no, UUID itemId, String itemCode, String itemName, BigDecimal plannedQty,
                                            String uom, String status, LocalDate plannedStart, LocalDate plannedEnd, int priority, long version) { }

    private PlanRow load(UUID id, boolean lock) {
        try {
            return jdbc.queryForObject("select * from wo.production_plan where id = ?" + (lock ? " for update" : ""), (rs, n) ->
                    new PlanRow(
                            rs.getObject("id", UUID.class),
                            rs.getString("no"),
                            rs.getObject("factory_id", UUID.class),
                            rs.getString("name"),
                            rs.getDate("period_from").toLocalDate(),
                            rs.getDate("period_to").toLocalDate(),
                            rs.getString("status"),
                            rs.getString("notes"),
                            rs.getObject("confirmed_by", UUID.class),
                            instant(rs.getTimestamp("confirmed_at")),
                            rs.getObject("closed_by", UUID.class),
                            instant(rs.getTimestamp("closed_at")),
                            rs.getString("status_reason"),
                            rs.getObject("created_by", UUID.class),
                            rs.getTimestamp("created_at").toInstant(),
                            rs.getLong("version")),
                    id);
        } catch (EmptyResultDataAccessException e) {
            throw new NotFoundException("Production plan not found");
        }
    }

    private List<LineRow> loadLines(UUID planId) {
        return jdbc.query("""
                select id, plan_id, line_no, item_id, item_code, item_name, base_uom, planned_qty, uom, planned_base_qty,
                       due_date, priority, source, source_ref, output_warehouse_id, notes
                  from wo.plan_line
                 where plan_id = ?
                 order by line_no""",
                (rs, n) -> new LineRow(
                        rs.getObject("id", UUID.class),
                        rs.getObject("plan_id", UUID.class),
                        rs.getInt("line_no"),
                        rs.getObject("item_id", UUID.class),
                        rs.getString("item_code"),
                        rs.getString("item_name"),
                        rs.getString("base_uom"),
                        rs.getBigDecimal("planned_qty"),
                        rs.getString("uom"),
                        rs.getBigDecimal("planned_base_qty"),
                        rs.getDate("due_date").toLocalDate(),
                        rs.getInt("priority"),
                        rs.getString("source"),
                        rs.getString("source_ref"),
                        rs.getObject("output_warehouse_id", UUID.class),
                        rs.getString("notes")),
                planId);
    }

    private Map<UUID, List<PlanLineWorkOrderRef>> loadWorkOrdersByLine(List<LineRow> lines) {
        if (lines.isEmpty()) {
            return Map.of();
        }
        List<UUID> lineIds = lines.stream().map(LineRow::id).toList();
        Map<UUID, List<PlanLineWorkOrderRef>> byLine = new HashMap<>();
        named.query("""
                select plan_line_id, id, no, status, planned_qty, planned_base_qty, uom, planned_start, planned_end, priority
                  from wo.work_order
                 where plan_line_id in (:lineIds)
                 order by created_at, no""",
                new MapSqlParameterSource("lineIds", lineIds),
                rs -> {
                    UUID lineId = rs.getObject("plan_line_id", UUID.class);
                    byLine.computeIfAbsent(lineId, k -> new ArrayList<>()).add(new PlanLineWorkOrderRef(
                            rs.getObject("id", UUID.class),
                            rs.getString("no"),
                            rs.getString("status"),
                            rs.getBigDecimal("planned_qty"),
                            rs.getBigDecimal("planned_base_qty"),
                            rs.getString("uom"),
                            localDate(rs.getDate("planned_start")),
                            localDate(rs.getDate("planned_end")),
                            rs.getInt("priority")));
                });
        return byLine;
    }

    private Map<UUID, List<ScheduledOperationItem>> loadOperationsByWo(List<ScheduledWorkOrderHeader> wos) {
        if (wos.isEmpty()) {
            return Map.of();
        }
        List<UUID> woIds = wos.stream().map(ScheduledWorkOrderHeader::id).toList();
        Map<UUID, List<ScheduledOperationItem>> byWo = new HashMap<>();
        named.query("""
                select wo_id, seq, name, workstation_type, workstation_id, workstation_code, status, planned_minutes
                  from wo.wo_operation
                 where wo_id in (:woIds)
                 order by seq""",
                new MapSqlParameterSource("woIds", woIds),
                rs -> {
                    UUID woId = rs.getObject("wo_id", UUID.class);
                    byWo.computeIfAbsent(woId, k -> new ArrayList<>()).add(new ScheduledOperationItem(
                            rs.getInt("seq"),
                            rs.getString("name"),
                            rs.getString("workstation_type"),
                            rs.getObject("workstation_id", UUID.class),
                            rs.getString("workstation_code"),
                            rs.getString("status"),
                            rs.getBigDecimal("planned_minutes")));
                });
        return byWo;
    }

    private ProductionPlanResponse toResponse(PlanRow p) {
        List<LineRow> lines = loadLines(p.id());
        Set<UUID> itemIds = new LinkedHashSet<>();
        for (LineRow l : lines) {
            itemIds.add(l.itemId());
        }
        Map<UUID, ItemAvailability> fgAvail = itemIds.isEmpty()
                ? Map.of()
                : availability.factoryAvailability(p.factoryId(), itemIds, Set.of(InventoryClass.FG));
        Map<UUID, List<PlanLineWorkOrderRef>> wosByLine = loadWorkOrdersByLine(lines);

        List<PlanLineResponse> lineResponses = new ArrayList<>(lines.size());
        for (LineRow l : lines) {
            List<PlanLineWorkOrderRef> refs = wosByLine.getOrDefault(l.id(), List.of());
            BigDecimal convertedBase = sumNonCancelledBase(refs);
            BigDecimal remainingBase = ProductionPlanValidation.remainingQty(l.plannedBaseQty(), convertedBase);
            ItemAvailability fg = fgAvail.get(l.itemId());
            BigDecimal fgAvailQty = fg == null ? BigDecimal.ZERO : fg.availableBase();
            lineResponses.add(new PlanLineResponse(
                    l.id(), l.lineNo(), l.itemId(), l.itemCode(), l.itemName(), l.baseUom(),
                    l.plannedQty(), l.uom(), l.plannedBaseQty(), l.dueDate(), l.priority(),
                    l.source(), l.sourceRef(), l.outputWarehouseId(), l.notes(),
                    fgAvailQty, convertedBase, remainingBase, refs));
        }

        return new ProductionPlanResponse(
                p.id(), p.no(), p.factoryId(), p.name(), p.periodFrom(), p.periodTo(), p.status(),
                p.notes(), p.confirmedBy(), p.confirmedAt(), p.closedBy(), p.closedAt(),
                p.statusReason(), p.createdBy(), p.createdAt(), p.version(), lineResponses);
    }

    private static BigDecimal sumNonCancelledBase(List<PlanLineWorkOrderRef> refs) {
        BigDecimal total = BigDecimal.ZERO;
        for (PlanLineWorkOrderRef ref : refs) {
            if (!"CANCELLED".equals(ref.status()) && ref.plannedBaseQty() != null) {
                total = total.add(ref.plannedBaseQty());
            }
        }
        return total;
    }

    /** Factory not visible ⇒ 404; visible without the permission ⇒ 403. */
    private void requireFactory(UUID factoryId, String permission) {
        ScopeContext ctx = scope.current();
        if (!ctx.can(VIEW, factoryId)) {
            throw new NotFoundException("Factory not found");
        }
        if (!ctx.can(permission, factoryId)) {
            throw new AccessDeniedException("Missing " + permission + " for this factory");
        }
    }

    private void requirePlan(PlanRow p, String permission) {
        if (!scope.current().can(VIEW, p.factoryId())) {
            throw new NotFoundException("Production plan not found");
        }
        requireFactory(p.factoryId(), permission);
    }

    private static Instant instant(Timestamp t) {
        return t == null ? null : t.toInstant();
    }

    private static LocalDate localDate(Date d) {
        return d == null ? null : d.toLocalDate();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static UUID currentStaff() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof AuditablePrincipal p) {
            return p.auditId();
        }
        throw new AccessDeniedException("Not authenticated");
    }
}
