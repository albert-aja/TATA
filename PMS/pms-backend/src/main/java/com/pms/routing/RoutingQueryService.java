package com.pms.routing;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
class RoutingQueryService implements RoutingQuery {

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;

    RoutingQueryService(JdbcTemplate jdbc, NamedParameterJdbcTemplate named) {
        this.jdbc = jdbc;
        this.named = named;
    }

    @Override
    public Optional<ApprovedRouting> currentApproved(UUID itemId, UUID factoryId) {
        return jdbc.query("""
                select r.id routing_id, v.id version_id, v.version_no
                  from rtg.routing r join rtg.routing_version v on v.id = r.current_version_id and v.status = 'APPROVED'
                 where r.item_id = ?""", (rs, n) -> {
                    UUID versionId = rs.getObject("version_id", UUID.class);
                    List<Operation> ops = jdbc.query("""
                            select o.id, o.seq, o.name, o.workstation_type, o.setup_min, o.run_min_per_unit, o.qc_required, a.workstation_id
                              from rtg.routing_operation o
                              left join rtg.operation_assignment a on a.routing_operation_id = o.id and a.factory_id = ?
                             where o.routing_version_id = ? order by o.seq""",
                            (r, i) -> new Operation(r.getObject("id", UUID.class), r.getInt("seq"), r.getString("name"), r.getString("workstation_type"),
                                    r.getBigDecimal("setup_min"), r.getBigDecimal("run_min_per_unit"), r.getBoolean("qc_required"),
                                    r.getObject("workstation_id", UUID.class)), factoryId, versionId);
                    return new ApprovedRouting(rs.getObject("routing_id", UUID.class), versionId, rs.getInt("version_no"), ops);
                }, itemId).stream().findFirst();
    }

    @Override
    public Map<UUID, BigDecimal> idealCycleSecondsByOperationIds(Collection<UUID> routingOperationIds) {
        if (routingOperationIds == null || routingOperationIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, BigDecimal> result = new HashMap<>();
        named.query("""
                select id, ideal_cycle_seconds
                  from rtg.routing_operation
                 where id in (:ids) and ideal_cycle_seconds is not null""",
                new MapSqlParameterSource("ids", routingOperationIds),
                rs -> {
                    result.put(rs.getObject("id", UUID.class), rs.getBigDecimal("ideal_cycle_seconds"));
                });
        return result;
    }
}
