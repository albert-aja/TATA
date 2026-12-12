package com.pms.inventory;

import com.pms.platform.audit.AuditService;
import com.pms.platform.audit.AuditablePrincipal;
import com.pms.platform.scope.ScopeContext;
import com.pms.platform.scope.ScopeGuard;
import com.pms.platform.web.ConflictException;
import com.pms.platform.web.NotFoundException;
import java.sql.Timestamp;
import java.util.List;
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

/** Factory-scoped read and acknowledgement operations on {@code inv.replenishment_signal}. */
@Service
@Transactional
class ReplenishmentService {

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;
    private final ScopeGuard scope;
    private final AuditService audit;

    ReplenishmentService(JdbcTemplate jdbc, ScopeGuard scope, AuditService audit) {
        this.jdbc = jdbc;
        this.named = new NamedParameterJdbcTemplate(jdbc);
        this.scope = scope;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    ReplenishmentPage list(UUID factoryId, String status, int page, int size) {
        Set<UUID> visible = scope.current().factoryIds("INV_VIEW");
        if (visible.isEmpty()) return new ReplenishmentPage(List.of(), 0);
        if (factoryId != null && !visible.contains(factoryId)) {
            throw new NotFoundException("Factory not found");
        }
        StringBuilder where = new StringBuilder(" where factory_id in (:factoryIds)");
        MapSqlParameterSource params = new MapSqlParameterSource("factoryIds", visible);
        if (factoryId != null) {
            where.append(" and factory_id = :factoryId");
            params.addValue("factoryId", factoryId);
        }
        if (status != null && !status.isBlank()) {
            where.append(" and status = :status");
            params.addValue("status", status.trim().toUpperCase());
        }
        Long total = named.queryForObject("select count(*) from inv.replenishment_signal" + where, params, Long.class);
        int safePage = Math.max(page, 0), safeSize = Math.min(Math.max(size, 1), 200);
        params.addValue("limit", safeSize).addValue("offset", (long) safePage * safeSize);
        List<ReplenishmentSignalResponse> rows = named.query("""
                select id, factory_id, item_id, item_code, item_name, base_uom,
                       on_hand_qty, reserved_qty, available_qty, reorder_point, safety_stock, suggested_qty,
                       status, acknowledged_by, acknowledged_at, resolved_at, updated_at
                  from inv.replenishment_signal""" + where + " order by updated_at desc limit :limit offset :offset",
                params, (rs, n) -> map(rs));
        return new ReplenishmentPage(rows, total == null ? 0L : total);
    }

    ReplenishmentSignalResponse acknowledge(UUID id) {
        ReplenishmentSignalResponse current = loadForUpdate(id);
        ScopeContext ctx = scope.current();
        if (!ctx.can("INV_VIEW", current.factoryId())) throw new NotFoundException("Replenishment signal not found");
        if (!ctx.can("INV_ADJUST", current.factoryId()) && !ctx.can("PROC_MANAGE", current.factoryId())) {
            throw new AccessDeniedException("Missing INV_ADJUST or PROC_MANAGE for this factory");
        }
        if ("RESOLVED".equals(current.status())) {
            throw new ConflictException("SIGNAL_ALREADY_RESOLVED", "Replenishment signal is already resolved");
        }
        if ("ACKNOWLEDGED".equals(current.status())) {
            return current;
        }
        jdbc.update("""
                update inv.replenishment_signal
                   set status = 'ACKNOWLEDGED', acknowledged_by = ?, acknowledged_at = now(), updated_at = now()
                 where id = ?""", currentStaff(), id);
        ReplenishmentSignalResponse updated = load(id);
        audit.record("REPLENISHMENT_ACKNOWLEDGED", "replenishment_signal", id, current.factoryId(), current, updated);
        return updated;
    }

    private ReplenishmentSignalResponse load(UUID id) {
        try {
            return jdbc.queryForObject("""
                    select id, factory_id, item_id, item_code, item_name, base_uom,
                           on_hand_qty, reserved_qty, available_qty, reorder_point, safety_stock, suggested_qty,
                           status, acknowledged_by, acknowledged_at, resolved_at, updated_at
                      from inv.replenishment_signal where id = ?""", (rs, n) -> map(rs), id);
        } catch (EmptyResultDataAccessException e) {
            throw new NotFoundException("Replenishment signal not found");
        }
    }

    private ReplenishmentSignalResponse loadForUpdate(UUID id) {
        try {
            return jdbc.queryForObject("""
                    select id, factory_id, item_id, item_code, item_name, base_uom,
                           on_hand_qty, reserved_qty, available_qty, reorder_point, safety_stock, suggested_qty,
                           status, acknowledged_by, acknowledged_at, resolved_at, updated_at
                      from inv.replenishment_signal where id = ? for update""", (rs, n) -> map(rs), id);
        } catch (EmptyResultDataAccessException e) {
            throw new NotFoundException("Replenishment signal not found");
        }
    }

    private static ReplenishmentSignalResponse map(java.sql.ResultSet rs) throws java.sql.SQLException {
        Timestamp ackAt = rs.getTimestamp("acknowledged_at");
        Timestamp resAt = rs.getTimestamp("resolved_at");
        return new ReplenishmentSignalResponse(
                rs.getObject("id", UUID.class),
                rs.getObject("factory_id", UUID.class),
                rs.getObject("item_id", UUID.class),
                rs.getString("item_code"),
                rs.getString("item_name"),
                rs.getString("base_uom"),
                rs.getBigDecimal("on_hand_qty"),
                rs.getBigDecimal("reserved_qty"),
                rs.getBigDecimal("available_qty"),
                rs.getBigDecimal("reorder_point"),
                rs.getBigDecimal("safety_stock"),
                rs.getBigDecimal("suggested_qty"),
                rs.getString("status"),
                rs.getObject("acknowledged_by", UUID.class),
                ackAt == null ? null : ackAt.toInstant(),
                resAt == null ? null : resAt.toInstant(),
                rs.getTimestamp("updated_at").toInstant());
    }

    private static UUID currentStaff() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof AuditablePrincipal p) return p.auditId();
        throw new AccessDeniedException("Not authenticated");
    }
}
