package com.pms.wo;

import com.pms.platform.scope.ScopeContext;
import com.pms.platform.scope.ScopeGuard;
import com.pms.platform.scope.ShiftDirectory;
import com.pms.platform.scope.WorkstationDirectory;
import com.pms.platform.scope.WorkstationDirectory.WorkstationRef;
import com.pms.platform.web.NotFoundException;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Aggregated workstation shop-floor station view (work orders, current shift, active downtime). */
@Service
@Transactional(readOnly = true)
class StationService {

    private final JdbcTemplate jdbc;
    private final WorkstationDirectory workstations;
    private final ShiftDirectory shifts;
    private final DowntimeService downtime;
    private final ScopeGuard scope;
    private final Clock clock;

    StationService(JdbcTemplate jdbc, WorkstationDirectory workstations, ShiftDirectory shifts,
                   DowntimeService downtime, ScopeGuard scope, Clock clock) {
        this.jdbc = jdbc;
        this.workstations = workstations;
        this.shifts = shifts;
        this.downtime = downtime;
        this.scope = scope;
        this.clock = clock;
    }

    StationResponse station(UUID workstationId) {
        WorkstationRef ws = workstations.findWorkstation(workstationId)
                .orElseThrow(() -> new NotFoundException("Workstation not found"));
        ScopeContext ctx = scope.current();
        boolean canWo = ctx.can("WO_VIEW", ws.factoryId());
        boolean canDt = ctx.can("DOWNTIME_VIEW", ws.factoryId());
        if (!canWo && !canDt) {
            throw new NotFoundException("Workstation not found");
        }

        StationShift currentShift = shifts.currentShiftForWorkstation(ws.id(), clock.instant())
                .map(s -> new StationShift(s.id(), s.code(), s.name(), s.startTime(), s.endTime(), s.breakMinutes(), s.crossesMidnight()))
                .orElse(null);

        List<StationWorkOrder> workOrders = canWo ? loadWorkOrders(ws.id()) : List.of();
        DowntimeEventResponse openDowntime = canDt ? loadOpenDowntime(ws.id()) : null;
        List<DowntimeCategoryResponse> categories = canDt ? downtime.listCategories(true) : List.of();

        return new StationResponse(
                new StationWorkstation(ws.id(), ws.factoryId(), ws.code(), ws.name(), ws.type(), ws.active()),
                currentShift, workOrders, openDowntime, categories);
    }

    private List<StationWorkOrder> loadWorkOrders(UUID workstationId) {
        List<StationWorkOrder> rows = jdbc.query("""
                select w.id, w.no, w.item_id, w.item_code, w.item_name, w.planned_qty, w.completed_base_qty,
                       w.uom, w.status, w.priority, w.output_warehouse_id,
                       min(op.seq) op_seq,
                       (array_agg(op.name order by op.seq))[1] op_name,
                       coalesce((select sum(m.qty_base) from wo.wo_movement m where m.wo_id = w.id and m.kind = 'SCRAP'), 0) scrap_qty
                  from wo.work_order w
                  join wo.wo_operation op on op.wo_id = w.id
                 where op.workstation_id = ?
                   and w.status in ('RELEASED', 'IN_PROGRESS', 'ON_HOLD')
                 group by w.id
                 order by w.priority asc, w.planned_start asc nulls last, w.no asc""",
                (rs, n) -> new StationWorkOrder(
                        rs.getObject("id", UUID.class),
                        rs.getString("no"),
                        rs.getObject("item_id", UUID.class),
                        rs.getString("item_code"),
                        rs.getString("item_name"),
                        rs.getBigDecimal("planned_qty"),
                        rs.getBigDecimal("completed_base_qty"),
                        rs.getBigDecimal("scrap_qty") == null ? BigDecimal.ZERO : rs.getBigDecimal("scrap_qty"),
                        rs.getString("uom"),
                        rs.getString("status"),
                        rs.getInt("priority"),
                        rs.getObject("output_warehouse_id", UUID.class),
                        rs.getInt("op_seq"),
                        rs.getString("op_name")),
                workstationId);
        return rows.stream()
                .sorted(Comparator.comparingInt((StationWorkOrder o) -> rankStatus(o.status()))
                        .thenComparingInt(StationWorkOrder::priority)
                        .thenComparing(StationWorkOrder::no))
                .toList();
    }

    static int rankStatus(String status) {
        return switch (status) {
            case "IN_PROGRESS" -> 0;
            case "RELEASED" -> 1;
            case "ON_HOLD" -> 2;
            default -> 3;
        };
    }

    private DowntimeEventResponse loadOpenDowntime(UUID workstationId) {
        List<DowntimeEventResponse> open = jdbc.query("""
                select id, factory_id, workstation_id, workstation_code, wo_id, wo_no, shift_id,
                       category_id, category_code, planned, reason, started_at, ended_at, duration_seconds,
                       recorded_by, stopped_by
                  from wo.downtime_event
                 where workstation_id = ? and ended_at is null
                 limit 1""",
                (rs, n) -> {
                    Timestamp ended = rs.getTimestamp("ended_at");
                    Long dur = rs.getObject("duration_seconds") == null ? null : rs.getLong("duration_seconds");
                    return new DowntimeEventResponse(
                            rs.getObject("id", UUID.class), rs.getObject("factory_id", UUID.class),
                            rs.getObject("workstation_id", UUID.class), rs.getString("workstation_code"),
                            rs.getObject("wo_id", UUID.class), rs.getString("wo_no"),
                            rs.getObject("shift_id", UUID.class), rs.getObject("category_id", UUID.class),
                            rs.getString("category_code"), rs.getBoolean("planned"), rs.getString("reason"),
                            rs.getTimestamp("started_at").toInstant(), ended == null ? null : ended.toInstant(),
                            dur, rs.getObject("recorded_by", UUID.class), rs.getObject("stopped_by", UUID.class), false);
                }, workstationId);
        return open.isEmpty() ? null : open.get(0);
    }
}
