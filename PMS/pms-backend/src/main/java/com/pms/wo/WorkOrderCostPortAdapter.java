package com.pms.wo;

import com.pms.platform.cost.WorkOrderCostPort;
import java.sql.Array;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
class WorkOrderCostPortAdapter implements WorkOrderCostPort {

    private final JdbcTemplate jdbc;

    WorkOrderCostPortAdapter(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<WoCostSnapshot> findWorkOrder(UUID woId) {
        List<WoCostSnapshot> headers = jdbc.query("""
                select id, no, factory_id, item_id, item_code, status,
                       planned_base_qty, completed_base_qty, actual_start, actual_end
                  from wo.work_order
                 where id = ?""",
                (rs, n) -> {
                    Timestamp start = rs.getTimestamp("actual_start");
                    Timestamp end = rs.getTimestamp("actual_end");
                    return new WoCostSnapshot(
                            rs.getObject("id", UUID.class),
                            rs.getString("no"),
                            rs.getObject("factory_id", UUID.class),
                            rs.getObject("item_id", UUID.class),
                            rs.getString("item_code"),
                            rs.getString("status"),
                            rs.getBigDecimal("planned_base_qty"),
                            rs.getBigDecimal("completed_base_qty"),
                            start == null ? null : start.toInstant(),
                            end == null ? null : end.toInstant(),
                            List.of(), List.of(), List.of());
                },
                woId);
        if (headers.isEmpty()) {
            return Optional.empty();
        }
        WoCostSnapshot h = headers.getFirst();

        List<WoOpFact> ops = jdbc.query("""
                select id, seq, name, workstation_id, status, planned_minutes, actual_minutes
                  from wo.wo_operation
                 where wo_id = ?
                 order by seq""",
                (rs, n) -> new WoOpFact(
                        rs.getObject("id", UUID.class),
                        rs.getInt("seq"),
                        rs.getString("name"),
                        rs.getObject("workstation_id", UUID.class),
                        rs.getString("status"),
                        rs.getBigDecimal("planned_minutes"),
                        rs.getBigDecimal("actual_minutes")),
                woId);

        List<WoMaterialFact> mats = jdbc.query("""
                select id, component_item_id, component_code, uom,
                       required_qty, issued_qty, consumed_qty, returned_qty, scrapped_qty, is_optional
                  from wo.wo_material_requirement
                 where wo_id = ?
                 order by line_no""",
                (rs, n) -> new WoMaterialFact(
                        rs.getObject("id", UUID.class),
                        rs.getObject("component_item_id", UUID.class),
                        rs.getString("component_code"),
                        rs.getString("uom"),
                        rs.getBigDecimal("required_qty"),
                        rs.getBigDecimal("issued_qty"),
                        rs.getBigDecimal("consumed_qty"),
                        rs.getBigDecimal("returned_qty"),
                        rs.getBigDecimal("scrapped_qty"),
                        rs.getBoolean("is_optional")),
                woId);

        List<WoMovementFact> movs = jdbc.query("""
                select id, kind, item_id, item_code, lot_id, lot_no, uom, qty_base, ledger_id, reason_code, serials, recorded_at
                  from wo.wo_movement
                 where wo_id = ?
                 order by recorded_at, line_idx""",
                (rs, n) -> new WoMovementFact(
                        rs.getObject("id", UUID.class),
                        rs.getString("kind"),
                        rs.getObject("item_id", UUID.class),
                        rs.getString("item_code"),
                        rs.getObject("lot_id", UUID.class),
                        rs.getString("lot_no"),
                        rs.getString("uom"),
                        rs.getBigDecimal("qty_base"),
                        rs.getObject("ledger_id", UUID.class),
                        rs.getString("reason_code"),
                        readSerials(rs.getArray("serials")),
                        rs.getTimestamp("recorded_at").toInstant()),
                woId);

        return Optional.of(new WoCostSnapshot(
                h.woId(), h.woNo(), h.factoryId(), h.itemId(), h.itemCode(), h.status(),
                h.plannedBaseQty(), h.completedBaseQty(), h.actualStart(), h.actualEnd(),
                ops, mats, movs));
    }

    private static List<String> readSerials(Array arr) throws SQLException {
        if (arr == null) {
            return List.of();
        }
        Object raw = arr.getArray();
        if (raw instanceof String[] ss) {
            return Arrays.asList(ss);
        }
        return List.of();
    }
}
