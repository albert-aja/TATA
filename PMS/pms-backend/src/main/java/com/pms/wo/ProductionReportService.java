package com.pms.wo;

import com.pms.platform.scope.FactoryDirectory;
import com.pms.platform.scope.FactoryDirectory.FactoryRef;
import com.pms.platform.scope.ScopeGuard;
import com.pms.platform.scope.ShiftDirectory;
import com.pms.platform.scope.WorkstationDirectory;
import com.pms.platform.scope.WorkstationDirectory.WorkstationRef;
import com.pms.platform.web.BusinessRuleException;
import com.pms.platform.web.CsvExport;
import com.pms.platform.web.NotFoundException;
import com.pms.routing.RoutingQuery;
import com.pms.wo.OeeCalculator.OeeInput;
import com.pms.wo.OeeCalculator.OeeResult;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Operational production (WIP, yield, scrap, on-time WO) and OEE-lite reports. */
@Service
@Transactional(readOnly = true)
class ProductionReportService {

    private static final String WO_VIEW = "WO_VIEW";
    private static final int MAX_PRODUCTION_DAYS = 366;
    private static final int MAX_OEE_DAYS = 90;

    private final NamedParameterJdbcTemplate named;
    private final ScopeGuard scope;
    private final FactoryDirectory factories;
    private final WorkstationDirectory workstations;
    private final ShiftDirectory shifts;
    private final RoutingQuery routings;
    private final Clock clock;

    ProductionReportService(NamedParameterJdbcTemplate named,
                            ScopeGuard scope,
                            FactoryDirectory factories,
                            WorkstationDirectory workstations,
                            ShiftDirectory shifts,
                            RoutingQuery routings,
                            Clock clock) {
        this.named = named;
        this.scope = scope;
        this.factories = factories;
        this.workstations = workstations;
        this.shifts = shifts;
        this.routings = routings;
        this.clock = clock;
    }

    ProductionReportResponse productionReport(UUID factoryId, LocalDate from, LocalDate to) {
        Set<UUID> targetFactories = resolveFactories(factoryId);
        ZoneId zone = factoryZone(factoryId);
        LocalDate effectiveTo = to != null ? to : LocalDate.now(clock.withZone(zone));
        LocalDate effectiveFrom = from != null ? from : effectiveTo.minusDays(30);
        validateDateRange(effectiveFrom, effectiveTo, MAX_PRODUCTION_DAYS);

        if (targetFactories.isEmpty()) {
            return new ProductionReportResponse(factoryId, effectiveFrom, effectiveTo,
                    0, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, null, 0, 0, 0, null, List.of());
        }

        Instant fromStart = effectiveFrom.atStartOfDay(zone).toInstant();
        Instant toExclusive = effectiveTo.plusDays(1).atStartOfDay(zone).toInstant();
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("factoryIds", targetFactories)
                .addValue("fromStart", Timestamp.from(fromStart))
                .addValue("toExclusive", Timestamp.from(toExclusive));

        Integer activeWos = named.queryForObject("""
                select count(*)
                  from wo.work_order
                 where factory_id in (:factoryIds)
                   and status in ('RELEASED', 'IN_PROGRESS', 'ON_HOLD')""",
                params, Integer.class);

        BigDecimal openWip = named.queryForObject("""
                select coalesce(sum(greatest(r.issued_qty - r.returned_qty - r.consumed_qty - r.scrapped_qty, 0)), 0)
                  from wo.wo_material_requirement r
                  join wo.work_order w on w.id = r.wo_id
                 where w.factory_id in (:factoryIds)
                   and w.status in ('RELEASED', 'IN_PROGRESS', 'ON_HOLD')""",
                params, BigDecimal.class);

        Map<UUID, BigDecimal[]> qtyByWoProduct = new LinkedHashMap<>();
        Map<UUID, String[]> metaByWoProduct = new HashMap<>();
        named.query("""
                select w.item_id as product_id,
                       w.item_code as product_code,
                       w.item_name as product_name,
                       coalesce(sum(case when m.kind = 'OUTPUT' then m.qty_base else 0 end), 0) as out_qty,
                       coalesce(sum(case when m.kind = 'SCRAP' then m.qty_base else 0 end), 0) as scrap_qty
                  from wo.wo_movement m
                  join wo.work_order w on w.id = m.wo_id
                 where w.factory_id in (:factoryIds)
                   and m.kind in ('OUTPUT', 'SCRAP')
                   and m.recorded_at >= :fromStart
                   and m.recorded_at < :toExclusive
                 group by w.item_id, w.item_code, w.item_name
                 order by w.item_code""",
                params,
                rs -> {
                    UUID itemId = rs.getObject("product_id", UUID.class);
                    qtyByWoProduct.put(itemId, new BigDecimal[]{rs.getBigDecimal("out_qty"), rs.getBigDecimal("scrap_qty")});
                    metaByWoProduct.put(itemId, new String[]{rs.getString("product_code"), rs.getString("product_name")});
                });

        List<ItemYieldRow> itemYields = new ArrayList<>();
        BigDecimal totalOutput = BigDecimal.ZERO;
        BigDecimal totalScrap = BigDecimal.ZERO;
        for (Map.Entry<UUID, BigDecimal[]> entry : qtyByWoProduct.entrySet()) {
            UUID itemId = entry.getKey();
            BigDecimal out = entry.getValue()[0];
            BigDecimal scrap = entry.getValue()[1];
            totalOutput = totalOutput.add(out);
            totalScrap = totalScrap.add(scrap);
            String[] meta = metaByWoProduct.get(itemId);
            itemYields.add(new ItemYieldRow(itemId, meta[0], meta[1], out, scrap, yieldPct(out, scrap)));
        }

        int[] onTimeCounts = new int[3]; // [onTime, late, unscheduled]
        named.query("""
                select w.planned_end, w.actual_end, w.factory_id
                  from wo.work_order w
                 where w.factory_id in (:factoryIds)
                   and w.status in ('COMPLETED', 'CLOSED')
                   and w.actual_end >= :fromStart
                   and w.actual_end < :toExclusive""",
                params,
                rs -> {
                    java.sql.Date plannedEndDate = rs.getDate("planned_end");
                    if (plannedEndDate == null) {
                        onTimeCounts[2]++;
                    } else {
                        UUID fId = rs.getObject("factory_id", UUID.class);
                        ZoneId fZone = factoryZone(fId);
                        LocalDate actualDate = rs.getTimestamp("actual_end").toInstant().atZone(fZone).toLocalDate();
                        if (!actualDate.isAfter(plannedEndDate.toLocalDate())) {
                            onTimeCounts[0]++;
                        } else {
                            onTimeCounts[1]++;
                        }
                    }
                });

        int scheduledTotal = onTimeCounts[0] + onTimeCounts[1];
        BigDecimal onTimePct = scheduledTotal == 0
                ? null
                : BigDecimal.valueOf(onTimeCounts[0] * 100.0).divide(BigDecimal.valueOf(scheduledTotal), 1, RoundingMode.HALF_UP);

        return new ProductionReportResponse(
                factoryId, effectiveFrom, effectiveTo,
                activeWos == null ? 0 : activeWos,
                openWip == null ? BigDecimal.ZERO : openWip,
                totalOutput, totalScrap, yieldPct(totalOutput, totalScrap),
                onTimeCounts[0], onTimeCounts[1], onTimeCounts[2], onTimePct, itemYields);
    }

    ResponseEntity<byte[]> productionCsv(UUID factoryId, LocalDate from, LocalDate to) {
        ProductionReportResponse report = productionReport(factoryId, from, to);
        List<String> headers = List.of("Item Code", "Item Name", "Output Qty Base", "Scrap Qty Base", "Yield Pct");
        List<List<Object>> rows = report.itemYields().stream()
                .map(r -> List.<Object>of(r.itemCode(), r.itemName(), r.outputQtyBase(), r.scrapQtyBase(),
                        r.yieldPct() == null ? "" : r.yieldPct()))
                .toList();
        return CsvExport.response("production-report.csv", headers, rows);
    }

    OeeReportResponse oeeReport(UUID factoryId, LocalDate from, LocalDate to) {
        Set<UUID> targetFactories = resolveFactories(factoryId);
        ZoneId zone = factoryZone(factoryId);
        LocalDate effectiveTo = to != null ? to : LocalDate.now(clock.withZone(zone));
        LocalDate effectiveFrom = from != null ? from : effectiveTo.minusDays(6);
        validateDateRange(effectiveFrom, effectiveTo, MAX_OEE_DAYS);

        if (targetFactories.isEmpty()) {
            return new OeeReportResponse(factoryId, effectiveFrom, effectiveTo, 0, 0, List.of());
        }

        Instant now = clock.instant();
        Instant horizonStart = effectiveFrom.atStartOfDay(zone).toInstant();
        Instant horizonEnd = effectiveTo.plusDays(1).atStartOfDay(zone).toInstant();
        Instant openCap = now.isBefore(horizonEnd) ? now : horizonEnd;

        List<WorkstationRef> allWorkstations = new ArrayList<>();
        Map<UUID, Integer> shiftMinutesByWs = new HashMap<>();
        for (UUID fId : targetFactories) {
            for (WorkstationRef ws : workstations.workstationsOfFactory(fId)) {
                if (ws.active()) {
                    allWorkstations.add(ws);
                }
            }
            shiftMinutesByWs.putAll(shifts.plannedMinutesByWorkstation(fId, effectiveFrom, effectiveTo));
        }
        allWorkstations.sort(Comparator.comparing(WorkstationRef::code));

        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("factoryIds", targetFactories)
                .addValue("fromStart", Timestamp.from(horizonStart))
                .addValue("toExclusive", Timestamp.from(horizonEnd));

        // Aggregate downtime per workstation clamped to reporting window
        Map<UUID, Long> unplannedSecByWs = new HashMap<>();
        Map<UUID, Long> plannedSecByWs = new HashMap<>();
        Set<UUID> staleOpenWs = new java.util.HashSet<>();
        named.query("""
                select workstation_id, planned, started_at, ended_at
                  from wo.downtime_event
                 where factory_id in (:factoryIds)
                   and started_at < :toExclusive
                   and (ended_at is null or ended_at > :fromStart)""",
                params,
                rs -> {
                    UUID wsId = rs.getObject("workstation_id", UUID.class);
                    boolean planned = rs.getBoolean("planned");
                    Instant start = rs.getTimestamp("started_at").toInstant();
                    Timestamp endedTs = rs.getTimestamp("ended_at");
                    if (endedTs == null && start.isBefore(horizonStart)) {
                        staleOpenWs.add(wsId);
                    }
                    Instant end = endedTs != null ? endedTs.toInstant() : openCap;
                    Instant clampedStart = start.isBefore(horizonStart) ? horizonStart : start;
                    Instant clampedEnd = end.isAfter(horizonEnd) ? horizonEnd : end;
                    long secs = Math.max(0L, Duration.between(clampedStart, clampedEnd).getSeconds());
                    if (planned) {
                        plannedSecByWs.merge(wsId, secs, Long::sum);
                    } else {
                        unplannedSecByWs.merge(wsId, secs, Long::sum);
                    }
                });

        // Aggregate WO outputs & defects within period
        Map<UUID, BigDecimal> outputByWo = new HashMap<>();
        named.query("""
                select m.wo_id, coalesce(sum(m.qty_base), 0) as qty_out
                  from wo.wo_movement m
                  join wo.work_order w on w.id = m.wo_id
                 where w.factory_id in (:factoryIds)
                   and m.kind = 'OUTPUT'
                   and m.recorded_at >= :fromStart
                   and m.recorded_at < :toExclusive
                 group by m.wo_id""",
                params,
                rs -> {
                    outputByWo.put(rs.getObject("wo_id", UUID.class), rs.getBigDecimal("qty_out"));
                });

        Map<UUID, BigDecimal> defectByWo = new HashMap<>();
        named.query("""
                select d.wo_id, coalesce(sum(d.qty), 0) as qty_def
                  from wo.wo_defect d
                  join wo.work_order w on w.id = d.wo_id
                 where w.factory_id in (:factoryIds)
                   and d.recorded_at >= :fromStart
                   and d.recorded_at < :toExclusive
                 group by d.wo_id""",
                params,
                rs -> {
                    defectByWo.put(rs.getObject("wo_id", UUID.class), rs.getBigDecimal("qty_def"));
                });

        Map<UUID, BigDecimal> goodByWs = new HashMap<>();
        Map<UUID, BigDecimal> defectByWs = new HashMap<>();
        Map<UUID, BigDecimal> idealNumeratorByWs = new HashMap<>();
        Map<UUID, BigDecimal> idealDenominatorByWs = new HashMap<>();
        Set<UUID> missingIdealWs = new java.util.HashSet<>();

        Set<UUID> relevantWos = new LinkedHashSet<>(outputByWo.keySet());
        relevantWos.addAll(defectByWo.keySet());
        if (!relevantWos.isEmpty()) {
            record WoOpRef(UUID woId, UUID workstationId, UUID routingOpId) { }
            List<WoOpRef> ops = named.query("""
                    select wo_id, workstation_id, routing_operation_id
                      from wo.wo_operation
                     where wo_id in (:woIds)
                       and workstation_id is not null
                       and status <> 'SKIPPED'""",
                    new MapSqlParameterSource("woIds", relevantWos),
                    (rs, n) -> new WoOpRef(
                            rs.getObject("wo_id", UUID.class),
                            rs.getObject("workstation_id", UUID.class),
                            rs.getObject("routing_operation_id", UUID.class)));

            Set<UUID> rtgOpIds = new LinkedHashSet<>();
            for (WoOpRef op : ops) {
                if (op.routingOpId() != null) {
                    rtgOpIds.add(op.routingOpId());
                }
            }
            Map<UUID, BigDecimal> idealByRtgOp = routings.idealCycleSecondsByOperationIds(rtgOpIds);

            // Track unique (woId, workstationId) to avoid double-counting good/defect qty across multiple ops on same WS
            Set<String> seenWoWs = new java.util.HashSet<>();
            for (WoOpRef op : ops) {
                BigDecimal woGood = outputByWo.getOrDefault(op.woId(), BigDecimal.ZERO);
                BigDecimal woDef = defectByWo.getOrDefault(op.woId(), BigDecimal.ZERO);
                BigDecimal woTotal = woGood.add(woDef);
                if (woTotal.signum() <= 0) {
                    continue;
                }
                if (seenWoWs.add(op.woId() + ":" + op.workstationId())) {
                    goodByWs.merge(op.workstationId(), woGood, BigDecimal::add);
                    defectByWs.merge(op.workstationId(), woDef, BigDecimal::add);
                }
                BigDecimal idealSec = op.routingOpId() == null ? null : idealByRtgOp.get(op.routingOpId());
                if (idealSec == null || idealSec.signum() <= 0) {
                    missingIdealWs.add(op.workstationId());
                } else {
                    idealNumeratorByWs.merge(op.workstationId(), idealSec.multiply(woTotal), BigDecimal::add);
                    idealDenominatorByWs.merge(op.workstationId(), woTotal, BigDecimal::add);
                }
            }
        }

        List<WorkstationOeeRow> rows = new ArrayList<>(allWorkstations.size());
        int computed = 0;
        int insufficient = 0;
        for (WorkstationRef ws : allWorkstations) {
            int plannedShiftMin = shiftMinutesByWs.getOrDefault(ws.id(), 0);
            long unplSec = unplannedSecByWs.getOrDefault(ws.id(), 0L);
            long planSec = plannedSecByWs.getOrDefault(ws.id(), 0L);
            BigDecimal good = goodByWs.getOrDefault(ws.id(), BigDecimal.ZERO);
            BigDecimal defect = defectByWs.getOrDefault(ws.id(), BigDecimal.ZERO);
            BigDecimal denom = idealDenominatorByWs.get(ws.id());
            BigDecimal weightedIdeal = (denom == null || denom.signum() <= 0)
                    ? null
                    : idealNumeratorByWs.get(ws.id()).divide(denom, 4, RoundingMode.HALF_UP);

            OeeResult res = OeeCalculator.compute(new OeeInput(
                    plannedShiftMin,
                    unplSec,
                    planSec,
                    good,
                    defect,
                    weightedIdeal,
                    missingIdealWs.contains(ws.id()),
                    staleOpenWs.contains(ws.id())));

            if ("COMPUTED".equals(res.dataStatus())) {
                computed++;
            } else {
                insufficient++;
            }
            rows.add(new WorkstationOeeRow(
                    ws.id(), ws.code(), ws.name(), ws.type(),
                    plannedShiftMin,
                    (int) (unplSec / 60L),
                    (int) (planSec / 60L),
                    good, defect,
                    res.dataStatus(), res.insufficientReason(),
                    res.availabilityPct(), res.performancePct(), res.qualityPct(), res.oeePct()));
        }

        return new OeeReportResponse(factoryId, effectiveFrom, effectiveTo, computed, insufficient, rows);
    }

    ResponseEntity<byte[]> oeeCsv(UUID factoryId, LocalDate from, LocalDate to) {
        OeeReportResponse report = oeeReport(factoryId, from, to);
        List<String> headers = List.of(
                "Workstation Code", "Workstation Name", "Type", "Planned Shift Min",
                "Unplanned Downtime Min", "Planned Downtime Min", "Good Qty", "Defect Qty",
                "Data Status", "Reason", "Availability Pct", "Performance Pct", "Quality Pct", "OEE Pct");
        List<List<Object>> rows = report.workstations().stream()
                .map(r -> List.<Object>of(
                        r.workstationCode(), r.workstationName(), r.workstationType(), r.plannedShiftMinutes(),
                        r.unplannedDowntimeMinutes(), r.plannedDowntimeMinutes(), r.goodQtyBase(), r.defectQtyBase(),
                        r.dataStatus(), r.insufficientReason() == null ? "" : r.insufficientReason(),
                        r.availabilityPct() == null ? "" : r.availabilityPct(),
                        r.performancePct() == null ? "" : r.performancePct(),
                        r.qualityPct() == null ? "" : r.qualityPct(),
                        r.oeePct() == null ? "" : r.oeePct()))
                .toList();
        return CsvExport.response("oee-lite-report.csv", headers, rows);
    }

    private Set<UUID> resolveFactories(UUID factoryId) {
        Set<UUID> visible = scope.current().factoryIds(WO_VIEW);
        if (factoryId != null) {
            if (!visible.contains(factoryId)) {
                throw new NotFoundException("Factory not found");
            }
            return Set.of(factoryId);
        }
        return visible;
    }

    private ZoneId factoryZone(UUID factoryId) {
        if (factoryId == null) {
            return ZoneOffset.UTC;
        }
        return factories.find(factoryId)
                .map(FactoryRef::timezone)
                .map(tz -> tz == null || tz.isBlank() ? ZoneOffset.UTC : ZoneId.of(tz))
                .orElse(ZoneOffset.UTC);
    }

    private static BigDecimal yieldPct(BigDecimal output, BigDecimal scrap) {
        BigDecimal total = output.add(scrap);
        if (total.signum() <= 0) {
            return null;
        }
        return output.multiply(BigDecimal.valueOf(100)).divide(total, 1, RoundingMode.HALF_UP);
    }

    private static void validateDateRange(LocalDate from, LocalDate to, int maxDays) {
        if (to.isBefore(from)) {
            throw new BusinessRuleException("End date cannot be before start date");
        }
        if (ChronoUnit.DAYS.between(from, to) > maxDays) {
            throw new BusinessRuleException("Date range cannot exceed " + maxDays + " days");
        }
    }
}
