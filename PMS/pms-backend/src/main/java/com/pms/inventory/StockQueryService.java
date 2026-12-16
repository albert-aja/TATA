package com.pms.inventory;

import com.pms.platform.scope.ScopeContext;
import com.pms.platform.scope.ScopeGuard;
import com.pms.platform.web.NotFoundException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read models over inv.*. Every query is filtered by the caller's INV_VIEW scope inside the SQL itself. */
@Service
@Transactional(readOnly = true)
class StockQueryService {

    private static final String VIEW = "INV_VIEW";
    private static final int DEFAULT_LIMIT = 100, MAX_LIMIT = 500;

    private final NamedParameterJdbcTemplate jdbc;
    private final ScopeGuard scope;

    StockQueryService(NamedParameterJdbcTemplate jdbc, ScopeGuard scope) {
        this.jdbc = jdbc;
        this.scope = scope;
    }

    List<StockRow> stock(UUID factoryId, UUID warehouseId, UUID binId, UUID itemId, UUID lotId, String inventoryClass) {
        MapSqlParameterSource p = new MapSqlParameterSource();
        List<String> where = new ArrayList<>(List.of("b.qty_on_hand > 0", scopeSql("b", p)));
        filter(where, p, "b.factory_id", "factoryId", factoryId);
        filter(where, p, "b.warehouse_id", "warehouseId", warehouseId);
        filter(where, p, "b.bin_id", "binId", binId);
        filter(where, p, "b.item_id", "itemId", itemId);
        filter(where, p, "b.lot_id", "lotId", lotId);
        if (inventoryClass != null && !inventoryClass.isBlank()) {
            where.add("b.inventory_class = :inventoryClass");
            p.addValue("inventoryClass", inventoryClass.toUpperCase());
        }
        return jdbc.query("""
                select b.factory_id, b.warehouse_id, b.bin_id, b.item_id, i.code item_code, i.name item_name, i.base_uom,
                       b.lot_id, l.lot_no, l.expires_at, b.inventory_class, b.qty_on_hand, b.qty_reserved,
                       (b.qty_on_hand - b.qty_reserved) qty_available
                  from inv.stock_balance b join item.item i on i.id = b.item_id left join inv.lot l on l.id = b.lot_id
                 where""" + " " + String.join(" and ", where) + " order by i.code, b.warehouse_id, b.bin_id, l.lot_no limit 2000", p,
                (rs, n) -> new StockRow(uuid(rs, "factory_id"), uuid(rs, "warehouse_id"), uuid(rs, "bin_id"), uuid(rs, "item_id"), rs.getString("item_code"),
                        rs.getString("item_name"), rs.getString("base_uom"), uuid(rs, "lot_id"), rs.getString("lot_no"), instant(rs, "expires_at"),
                        rs.getString("inventory_class"), rs.getBigDecimal("qty_on_hand"), rs.getBigDecimal("qty_reserved"), rs.getBigDecimal("qty_available")));
    }

    List<LedgerRow> ledger(UUID factoryId, UUID warehouseId, UUID itemId, Instant from, Instant to, Integer limit) {
        return ledger(factoryId, warehouseId, itemId, from, to, limit, null);
    }

    List<LedgerRow> ledger(UUID factoryId, UUID warehouseId, UUID itemId, Instant from, Instant to,
                           Integer limit, String after) {
        MapSqlParameterSource p = new MapSqlParameterSource();
        List<String> where = new ArrayList<>(List.of(scopeSql("l", p)));
        filter(where, p, "l.factory_id", "factoryId", factoryId);
        filter(where, p, "l.warehouse_id", "warehouseId", warehouseId);
        filter(where, p, "l.item_id", "itemId", itemId);
        if (from != null) {
            where.add("l.occurred_at >= :from");
            p.addValue("from", Timestamp.from(from));
        }
        if (to != null) {
            where.add("l.occurred_at <= :to");
            p.addValue("to", Timestamp.from(to));
        }
        if (after != null && !after.isBlank()) {
            String[] parts = after.split("\\|", 2);
            if (parts.length != 2) {
                throw new IllegalArgumentException("Invalid cursor");
            }
            Instant afterAt = Instant.parse(parts[0]);
            UUID afterId = UUID.fromString(parts[1]);
            where.add("(l.occurred_at < :afterAt or (l.occurred_at = :afterAt and l.id < :afterId))");
            p.addValue("afterAt", Timestamp.from(afterAt));
            p.addValue("afterId", afterId);
        }
        int safeLimit = com.pms.platform.web.Pagination.clampSize(limit);
        p.addValue("limit", safeLimit + 1);
        return jdbc.query("""
                select l.id, l.occurred_at, l.warehouse_id, l.bin_id, l.item_id, i.code item_code, l.lot_id, lot.lot_no, l.inventory_class, l.movement_kind,
                       l.qty_delta, l.uom, l.qty_delta_base, l.source_doc_type, l.source_doc_id, l.reverses_ledger_id,
                       (select coalesce(array_agg(u.serial_no order by u.serial_no), '{}') from inv.stock_ledger_serial ls
                          join inv.serial_unit u on u.id = ls.serial_unit_id where ls.ledger_id = l.id) as serials
                  from inv.stock_ledger l join item.item i on i.id = l.item_id left join inv.lot lot on lot.id = l.lot_id
                 where""" + " " + String.join(" and ", where) + " order by l.occurred_at desc, l.id desc limit :limit", p,
                (rs, n) -> new LedgerRow(uuid(rs, "id"), instant(rs, "occurred_at"), uuid(rs, "warehouse_id"), uuid(rs, "bin_id"), uuid(rs, "item_id"),
                        rs.getString("item_code"), uuid(rs, "lot_id"), rs.getString("lot_no"), rs.getString("inventory_class"), rs.getString("movement_kind"),
                        rs.getBigDecimal("qty_delta"), rs.getString("uom"), rs.getBigDecimal("qty_delta_base"), rs.getString("source_doc_type"),
                        uuid(rs, "source_doc_id"), uuid(rs, "reverses_ledger_id"), strings(rs, "serials")));
    }

    List<LotRow> lots(UUID itemId) {
        MapSqlParameterSource p = new MapSqlParameterSource();
        List<String> where = new ArrayList<>(List.of("exists (select 1 from inv.stock_ledger l where l.lot_id = lot.id and " + scopeSql("l", p) + ")"));
        filter(where, p, "lot.item_id", "itemId", itemId);
        return jdbc.query("""
                select lot.id, lot.item_id, i.code item_code, lot.lot_no, lot.manufactured_at, lot.expires_at, lot.status
                  from inv.lot lot join item.item i on i.id = lot.item_id
                 where""" + " " + String.join(" and ", where) + " order by i.code, lot.lot_no limit " + MAX_LIMIT, p,
                (rs, n) -> new LotRow(uuid(rs, "id"), uuid(rs, "item_id"), rs.getString("item_code"), rs.getString("lot_no"),
                        instant(rs, "manufactured_at"), instant(rs, "expires_at"), rs.getString("status")));
    }

    List<SerialRow> serials(UUID itemId, String serialNo, UUID warehouseId) {
        MapSqlParameterSource p = new MapSqlParameterSource();
        List<String> where = new ArrayList<>(List.of("exists (select 1 from inv.stock_ledger_serial ls join inv.stock_ledger l on l.id = ls.ledger_id"
                + " where ls.serial_unit_id = u.id and " + scopeSql("l", p) + ")"));
        filter(where, p, "u.item_id", "itemId", itemId);
        filter(where, p, "u.warehouse_id", "warehouseId", warehouseId);
        if (serialNo != null && !serialNo.isBlank()) {
            where.add("u.serial_no = :serialNo");
            p.addValue("serialNo", serialNo.trim());
        }
        String here = scopeSql("u", p);
        return jdbc.query("""
                select u.id, u.item_id, i.code item_code, u.serial_no, lot.lot_no,
                       case when u.status = 'IN_STOCK' and not""" + " " + here + """
                            then 'ELSEWHERE' else u.status end status,
                       case when""" + " " + here + """
                            or u.status <> 'IN_STOCK' then u.factory_id end factory_id,
                       case when""" + " " + here + """
                            then u.warehouse_id end warehouse_id,
                       case when""" + " " + here + """
                            then u.bin_id end bin_id
                  from inv.serial_unit u join item.item i on i.id = u.item_id left join inv.lot lot on lot.id = u.lot_id
                 where""" + " " + String.join(" and ", where) + " order by i.code, u.serial_no limit " + MAX_LIMIT, p,
                (rs, n) -> new SerialRow(uuid(rs, "id"), uuid(rs, "item_id"), rs.getString("item_code"), rs.getString("serial_no"), rs.getString("lot_no"),
                        rs.getString("status"), uuid(rs, "factory_id"), uuid(rs, "warehouse_id"), uuid(rs, "bin_id")));
    }

    /** Ledger sum versus balance per stock key for a whole factory; empty means consistent. */
    List<Mismatch> reconcile(UUID factoryId) {
        if (!scope.current().can(VIEW, factoryId)) {
            throw new NotFoundException("Factory not found");
        }
        MapSqlParameterSource p = new MapSqlParameterSource("factoryId", factoryId).addValue("nil", InventoryPostingService.NIL);
        return jdbc.query("""
                with l as (
                    select warehouse_id, coalesce(bin_id, :nil) bin_key, item_id, coalesce(lot_id, :nil) lot_key, inventory_class, sum(qty_delta_base) q
                      from inv.stock_ledger where factory_id = :factoryId group by 1, 2, 3, 4, 5),
                b as (
                    select warehouse_id, bin_key, item_id, lot_key, inventory_class, qty_on_hand q
                      from inv.stock_balance where factory_id = :factoryId)
                select coalesce(l.warehouse_id, b.warehouse_id) warehouse_id, coalesce(l.bin_key, b.bin_key) bin_key, coalesce(l.item_id, b.item_id) item_id,
                       coalesce(l.lot_key, b.lot_key) lot_key, coalesce(l.inventory_class, b.inventory_class) inventory_class,
                       coalesce(l.q, 0) ledger_qty, coalesce(b.q, 0) balance_qty
                  from l full join b on l.warehouse_id = b.warehouse_id and l.bin_key = b.bin_key and l.item_id = b.item_id
                                    and l.lot_key = b.lot_key and l.inventory_class = b.inventory_class
                 where coalesce(l.q, 0) <> coalesce(b.q, 0)
                 order by 1, 3""", p,
                (rs, n) -> new Mismatch(uuid(rs, "warehouse_id"), nilToNull(uuid(rs, "bin_key")), uuid(rs, "item_id"), nilToNull(uuid(rs, "lot_key")),
                        rs.getString("inventory_class"), rs.getBigDecimal("ledger_qty"), rs.getBigDecimal("balance_qty")));
    }

    // ------------------------------------------------------------ helpers
    /** SQL fragment limiting rows of the given alias to factories/warehouses the caller may view. */
    private String scopeSql(String alias, MapSqlParameterSource p) {
        ScopeContext ctx = scope.current();
        Set<UUID> factories = ctx.factoryIds(VIEW);
        Set<UUID> warehouses = ctx.warehouseIds(VIEW);
        List<String> parts = new ArrayList<>();
        if (!factories.isEmpty()) {
            String name = "scopeFactories" + alias;
            parts.add(alias + ".factory_id in (:" + name + ")");
            p.addValue(name, factories);
        }
        if (!warehouses.isEmpty()) {
            String name = "scopeWarehouses" + alias;
            parts.add(alias + ".warehouse_id in (:" + name + ")");
            p.addValue(name, warehouses);
        }
        return parts.isEmpty() ? "1 = 0" : "(" + String.join(" or ", parts) + ")";
    }

    private static void filter(List<String> where, MapSqlParameterSource p, String column, String name, UUID value) {
        if (value != null) {
            where.add(column + " = :" + name);
            p.addValue(name, value);
        }
    }

    private static int clamp(Integer limit) {
        return limit == null ? DEFAULT_LIMIT : Math.max(1, Math.min(MAX_LIMIT, limit));
    }

    private static UUID uuid(ResultSet rs, String col) throws SQLException {
        return rs.getObject(col, UUID.class);
    }

    private static UUID nilToNull(UUID id) {
        return InventoryPostingService.NIL.equals(id) ? null : id;
    }

    private static Instant instant(ResultSet rs, String col) throws SQLException {
        Timestamp t = rs.getTimestamp(col);
        return t == null ? null : t.toInstant();
    }

    private static List<String> strings(ResultSet rs, String col) throws SQLException {
        java.sql.Array a = rs.getArray(col);
        return a == null ? List.of() : Arrays.asList((String[]) a.getArray());
    }
}
