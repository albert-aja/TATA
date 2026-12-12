package com.pms.inventory;

import com.pms.item.ItemInfo;
import com.pms.item.ItemQuery;
import com.pms.platform.scope.LocationDirectory;
import com.pms.platform.scope.ScopeCatalog;
import com.pms.platform.scope.ScopeContext;
import com.pms.platform.scope.ScopeGuard;
import com.pms.platform.web.BusinessRuleException;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Owns inv.reservation and inv.stock_balance.qty_reserved. All mutations join the caller's transaction so
 * work order release, cancel, completion, and issues keep reservations and balances strictly consistent.
 */
@Service
public class ReservationService {

    private static final UUID NIL = InventoryPostingService.NIL;

    public record AutoLine(UUID sourceLineId, UUID itemId, BigDecimal qty) { }

    public record Shortage(UUID sourceLineId, UUID itemId, String itemCode, BigDecimal requestedQty, BigDecimal reservedQty, BigDecimal shortQty) { }

    public record ReserveResult(List<ReservationView> reservations, Map<UUID, BigDecimal> reservedByLine, List<Shortage> shortages) { }

    public record ReservationView(UUID id, UUID factoryId, UUID warehouseId, UUID binId, UUID itemId, String itemCode, String itemName,
                                  String baseUom, UUID lotId, String lotNo, Instant lotExpiresAt, String inventoryClass,
                                  BigDecimal qtyReserved, BigDecimal qtyFulfilled, BigDecimal qtyRemaining, String status,
                                  String sourceDocType, UUID sourceDocId, UUID sourceLineId, Instant createdAt,
                                  Instant releasedAt, String releaseReason) { }

    public record PageResult(List<ReservationView> items, long totalCount) { }

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate namedJdbc;
    private final ItemQuery items;
    private final ScopeCatalog catalog;
    private final LocationDirectory locations;
    private final ScopeGuard scope;
    private final Clock clock;

    ReservationService(JdbcTemplate jdbc, NamedParameterJdbcTemplate namedJdbc, ItemQuery items,
                       ScopeCatalog catalog, LocationDirectory locations, ScopeGuard scope, Clock clock) {
        this.jdbc = jdbc;
        this.namedJdbc = namedJdbc;
        this.items = items;
        this.catalog = catalog;
        this.locations = locations;
        this.scope = scope;
        this.clock = clock;
    }

    /** Allocates available RAW/PACKAGING stock FEFO (earlier expiry first, skipping expired/quarantined/rejected lots). */
    @Transactional(propagation = Propagation.MANDATORY)
    public ReserveResult reserveAuto(UUID factoryId, String sourceDocType, UUID sourceDocId, List<AutoLine> lines,
                                     UUID preferredWarehouseId, UUID actorId) {
        if (preferredWarehouseId != null) {
            UUID wf = catalog.factoryOfWarehouse(preferredWarehouseId)
                    .orElseThrow(() -> new BusinessRuleException("Warehouse not found"));
            if (!wf.equals(factoryId)) {
                throw new BusinessRuleException("The warehouse does not belong to this factory");
            }
        }
        List<AutoLine> sorted = new ArrayList<>(lines);
        sorted.sort(Comparator.comparing(AutoLine::itemId).thenComparing(AutoLine::sourceLineId));

        Instant now = clock.instant();
        List<UUID> createdIds = new ArrayList<>();
        Map<UUID, BigDecimal> reservedByLine = new HashMap<>();
        List<Shortage> shortages = new ArrayList<>();

        for (AutoLine line : sorted) {
            if (line.qty() == null || line.qty().signum() <= 0) {
                continue;
            }
            ItemInfo item = items.find(line.itemId()).orElseThrow(() -> new BusinessRuleException("Item not found"));
            BigDecimal remainingNeed = line.qty();
            BigDecimal allocated = BigDecimal.ZERO;

            StringBuilder sql = new StringBuilder("""
                    select b.warehouse_id, b.bin_id, b.bin_key, b.lot_id, b.lot_key, b.inventory_class,
                           (b.qty_on_hand - b.qty_reserved) as avail
                      from inv.stock_balance b
                      left join inv.lot l on l.id = b.lot_id
                     where b.factory_id = ?
                       and b.item_id = ?
                       and b.inventory_class in ('RAW', 'PACKAGING')
                       and (b.qty_on_hand - b.qty_reserved) > 0
                       and (b.lot_id is null or (l.status = 'AVAILABLE' and (l.expires_at is null or l.expires_at > ?)))
                    """);
            List<Object> args = new ArrayList<>();
            args.add(factoryId);
            args.add(line.itemId());
            args.add(Timestamp.from(now));
            if (preferredWarehouseId != null) {
                sql.append(" and b.warehouse_id = ?");
                args.add(preferredWarehouseId);
            }
            sql.append("""
                     order by l.expires_at asc nulls last,
                              l.manufactured_at asc nulls last,
                              case when b.inventory_class = 'RAW' then 0 else 1 end,
                              b.warehouse_id, b.bin_key, b.lot_key
                     for update of b""");

            List<Map<String, Object>> candidates = jdbc.queryForList(sql.toString(), args.toArray());
            for (Map<String, Object> row : candidates) {
                if (remainingNeed.signum() <= 0) {
                    break;
                }
                BigDecimal avail = (BigDecimal) row.get("avail");
                if (avail == null || avail.signum() <= 0) {
                    continue;
                }
                BigDecimal take = remainingNeed.min(avail);
                UUID warehouseId = (UUID) row.get("warehouse_id");
                UUID binId = (UUID) row.get("bin_id");
                UUID binKey = (UUID) row.get("bin_key");
                UUID lotId = (UUID) row.get("lot_id");
                UUID lotKey = (UUID) row.get("lot_key");
                String cls = (String) row.get("inventory_class");

                jdbc.update("""
                        update inv.stock_balance
                           set qty_reserved = qty_reserved + ?, updated_at = ?
                         where warehouse_id = ? and bin_key = ? and item_id = ? and lot_key = ? and inventory_class = ?""",
                        take, Timestamp.from(now), warehouseId, binKey, line.itemId(), lotKey, cls);

                UUID resId = UUID.randomUUID();
                jdbc.update("""
                        insert into inv.reservation(id, created_at, updated_at, created_by, updated_by, factory_id, warehouse_id,
                            bin_id, bin_key, item_id, lot_id, lot_key, inventory_class, qty_reserved, qty_fulfilled, status,
                            source_doc_type, source_doc_id, source_line_id)
                        values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, 'ACTIVE', ?, ?, ?)""",
                        resId, Timestamp.from(now), Timestamp.from(now), actorId, actorId, factoryId, warehouseId,
                        binId, binKey, line.itemId(), lotId, lotKey, cls, take, sourceDocType, sourceDocId, line.sourceLineId());
                createdIds.add(resId);
                allocated = allocated.add(take);
                remainingNeed = remainingNeed.subtract(take);
            }
            reservedByLine.put(line.sourceLineId(), allocated);
            if (remainingNeed.signum() > 0) {
                shortages.add(new Shortage(line.sourceLineId(), line.itemId(), item.code(), line.qty(), allocated, remainingNeed));
            }
        }
        List<ReservationView> created = createdIds.isEmpty() ? List.of() : loadByIds(createdIds);
        return new ReserveResult(created, reservedByLine, shortages);
    }

    /** Reserves stock at an explicit location (warehouse, optional bin, optional lot). */
    @Transactional(propagation = Propagation.MANDATORY)
    public ReservationView reserveExplicit(UUID factoryId, UUID warehouseId, UUID binId, UUID itemId, UUID lotId,
                                           InventoryClass cls, BigDecimal qty, String sourceDocType, UUID sourceDocId,
                                           UUID sourceLineId, UUID actorId) {
        if (qty == null || qty.signum() <= 0) {
            throw new BusinessRuleException("Reserved quantity must be greater than zero");
        }
        UUID wf = catalog.factoryOfWarehouse(warehouseId).orElseThrow(() -> new BusinessRuleException("Warehouse not found"));
        if (!wf.equals(factoryId)) {
            throw new BusinessRuleException("The warehouse does not belong to this factory");
        }
        if (binId != null && !locations.warehouseOfBin(binId).map(warehouseId::equals).orElse(false)) {
            throw new BusinessRuleException("The bin does not belong to this warehouse");
        }
        ItemInfo item = items.find(itemId).orElseThrow(() -> new BusinessRuleException("Item not found"));
        Instant now = clock.instant();
        if (item.lotTracked()) {
            if (lotId == null) {
                throw new BusinessRuleException(item.code() + " is lot tracked: a lot is required");
            }
            List<Map<String, Object>> lotRows = jdbc.queryForList(
                    "select item_id, lot_no, status, expires_at from inv.lot where id = ?", lotId);
            if (lotRows.isEmpty() || !itemId.equals(lotRows.get(0).get("item_id"))) {
                throw new BusinessRuleException("The lot does not belong to this item");
            }
            String status = (String) lotRows.get(0).get("status");
            String lotNo = (String) lotRows.get(0).get("lot_no");
            Timestamp expTs = (Timestamp) lotRows.get(0).get("expires_at");
            if ("QUARANTINE".equals(status)) {
                throw new BusinessRuleException("LOT_QUARANTINED", "Lot " + lotNo + " is quarantined and cannot be reserved");
            }
            if ("REJECTED".equals(status)) {
                throw new BusinessRuleException("LOT_REJECTED", "Lot " + lotNo + " is rejected and cannot be reserved");
            }
            if ("EXPIRED".equals(status) || (expTs != null && !expTs.toInstant().isAfter(now))) {
                throw new BusinessRuleException("LOT_EXPIRED", "Lot " + lotNo + " is expired and cannot be reserved");
            }
        } else if (lotId != null) {
            throw new BusinessRuleException(item.code() + " is not lot tracked: remove the lot");
        }

        UUID binKey = binId == null ? NIL : binId;
        UUID lotKey = lotId == null ? NIL : lotId;
        InventoryClass targetClass = cls == null ? InventoryClass.RAW : cls;
        List<BigDecimal> updated = jdbc.queryForList("""
                update inv.stock_balance
                   set qty_reserved = qty_reserved + ?, updated_at = ?
                 where warehouse_id = ? and bin_key = ? and item_id = ? and lot_key = ? and inventory_class = ?
                   and (qty_on_hand - qty_reserved) >= ?
                returning (qty_on_hand - qty_reserved)""", BigDecimal.class,
                qty, Timestamp.from(now), warehouseId, binKey, itemId, lotKey, targetClass.name(), qty);
        if (updated.isEmpty()) {
            throw new BusinessRuleException("INSUFFICIENT_STOCK",
                    "Insufficient available stock for " + item.code() + " in this location",
                    Map.of("itemCode", item.code()));
        }

        UUID resId = UUID.randomUUID();
        jdbc.update("""
                insert into inv.reservation(id, created_at, updated_at, created_by, updated_by, factory_id, warehouse_id,
                    bin_id, bin_key, item_id, lot_id, lot_key, inventory_class, qty_reserved, qty_fulfilled, status,
                    source_doc_type, source_doc_id, source_line_id)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, 'ACTIVE', ?, ?, ?)""",
                resId, Timestamp.from(now), Timestamp.from(now), actorId, actorId, factoryId, warehouseId,
                binId, binKey, itemId, lotId, lotKey, targetClass.name(), qty, sourceDocType, sourceDocId, sourceLineId);
        return loadByIds(List.of(resId)).get(0);
    }

    /** Consumes matching reservations for an issue line before the ledger debit runs, freeing qty_reserved on stock_balance. */
    @Transactional(propagation = Propagation.MANDATORY)
    public BigDecimal consumeForIssue(UUID warehouseId, UUID binId, UUID itemId, UUID lotId, InventoryClass cls,
                                      BigDecimal qty, String sourceDocType, UUID sourceDocId, UUID sourceLineId) {
        if (qty == null || qty.signum() <= 0) {
            return BigDecimal.ZERO;
        }
        UUID binKey = binId == null ? NIL : binId;
        UUID lotKey = lotId == null ? NIL : lotId;
        String invClass = (cls == null ? InventoryClass.RAW : cls).name();
        List<Map<String, Object>> rows = jdbc.queryForList("""
                select id, qty_reserved, qty_fulfilled
                  from inv.reservation
                 where source_doc_type = ? and source_doc_id = ? and source_line_id = ?
                   and warehouse_id = ? and bin_key = ? and item_id = ? and lot_key = ? and inventory_class = ?
                   and status in ('ACTIVE', 'PARTIAL')
                 order by created_at, id
                 for update""",
                sourceDocType, sourceDocId, sourceLineId, warehouseId, binKey, itemId, lotKey, invClass);
        if (rows.isEmpty()) {
            return BigDecimal.ZERO;
        }
        BigDecimal remainingToTake = qty;
        BigDecimal totalTaken = BigDecimal.ZERO;
        Instant now = clock.instant();
        for (Map<String, Object> r : rows) {
            if (remainingToTake.signum() <= 0) {
                break;
            }
            UUID resId = (UUID) r.get("id");
            BigDecimal qRes = (BigDecimal) r.get("qty_reserved");
            BigDecimal qFul = (BigDecimal) r.get("qty_fulfilled");
            BigDecimal avail = qRes.subtract(qFul);
            if (avail.signum() <= 0) {
                continue;
            }
            BigDecimal take = remainingToTake.min(avail);
            BigDecimal newFul = qFul.add(take);
            String newStatus = newFul.compareTo(qRes) >= 0 ? "CONSUMED" : "PARTIAL";
            jdbc.update("""
                    update inv.reservation
                       set qty_fulfilled = ?, status = ?, updated_at = ?
                     where id = ?""", newFul, newStatus, Timestamp.from(now), resId);
            totalTaken = totalTaken.add(take);
            remainingToTake = remainingToTake.subtract(take);
        }
        if (totalTaken.signum() > 0) {
            jdbc.update("""
                    update inv.stock_balance
                       set qty_reserved = qty_reserved - ?, updated_at = ?
                     where warehouse_id = ? and bin_key = ? and item_id = ? and lot_key = ? and inventory_class = ?""",
                    totalTaken, Timestamp.from(now), warehouseId, binKey, itemId, lotKey, invClass);
        }
        return totalTaken;
    }

    /** Trims excess active reservations for a requirement line so total reserved never exceeds remaining required quantity. */
    @Transactional(propagation = Propagation.MANDATORY)
    public BigDecimal trimExcessForLine(String sourceDocType, UUID sourceDocId, UUID sourceLineId, BigDecimal maxKeep,
                                        String reason, UUID actorId) {
        BigDecimal targetMax = maxKeep.max(BigDecimal.ZERO);
        List<Map<String, Object>> rows = jdbc.queryForList("""
                select id, warehouse_id, bin_key, item_id, lot_key, inventory_class, qty_reserved, qty_fulfilled
                  from inv.reservation
                 where source_doc_type = ? and source_doc_id = ? and source_line_id = ?
                   and status in ('ACTIVE', 'PARTIAL')
                 order by created_at desc, id desc
                 for update""", sourceDocType, sourceDocId, sourceLineId);
        BigDecimal totalActive = rows.stream()
                .map(r -> ((BigDecimal) r.get("qty_reserved")).subtract((BigDecimal) r.get("qty_fulfilled")))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (totalActive.compareTo(targetMax) <= 0) {
            return totalActive;
        }
        BigDecimal excess = totalActive.subtract(targetMax);
        Instant now = clock.instant();
        for (Map<String, Object> r : rows) {
            if (excess.signum() <= 0) {
                break;
            }
            UUID resId = (UUID) r.get("id");
            BigDecimal qRes = (BigDecimal) r.get("qty_reserved");
            BigDecimal qFul = (BigDecimal) r.get("qty_fulfilled");
            BigDecimal rem = qRes.subtract(qFul);
            if (rem.signum() <= 0) {
                continue;
            }
            BigDecimal drop = excess.min(rem);
            jdbc.update("""
                    update inv.stock_balance
                       set qty_reserved = qty_reserved - ?, updated_at = ?
                     where warehouse_id = ? and bin_key = ? and item_id = ? and lot_key = ? and inventory_class = ?""",
                    drop, Timestamp.from(now), r.get("warehouse_id"), r.get("bin_key"), r.get("item_id"),
                    r.get("lot_key"), r.get("inventory_class"));

            if (drop.compareTo(rem) == 0) {
                if (qFul.signum() > 0) {
                    jdbc.update("""
                            update inv.reservation
                               set qty_reserved = qty_fulfilled, status = 'CONSUMED', released_at = ?, release_reason = ?,
                                   updated_by = ?, updated_at = ?
                             where id = ?""", Timestamp.from(now), reason, actorId, Timestamp.from(now), resId);
                } else {
                    jdbc.update("""
                            update inv.reservation
                               set status = 'RELEASED', released_at = ?, release_reason = ?, updated_by = ?, updated_at = ?
                             where id = ?""", Timestamp.from(now), reason, actorId, Timestamp.from(now), resId);
                }
            } else {
                jdbc.update("""
                        update inv.reservation
                           set qty_reserved = qty_reserved - ?, updated_by = ?, updated_at = ?
                         where id = ?""", drop, actorId, Timestamp.from(now), resId);
            }
            excess = excess.subtract(drop);
        }
        return targetMax;
    }

    /** Releases all active/partial reservations for a source document (on cancel, completion, or manual release). */
    @Transactional(propagation = Propagation.MANDATORY)
    public int releaseAllForSource(String sourceDocType, UUID sourceDocId, String reason, UUID actorId) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                select id, warehouse_id, bin_key, item_id, lot_key, inventory_class, qty_reserved, qty_fulfilled
                  from inv.reservation
                 where source_doc_type = ? and source_doc_id = ? and status in ('ACTIVE', 'PARTIAL')
                 order by warehouse_id, bin_key, item_id, lot_key, inventory_class, id
                 for update""", sourceDocType, sourceDocId);
        if (rows.isEmpty()) {
            return 0;
        }
        Instant now = clock.instant();
        for (Map<String, Object> r : rows) {
            UUID resId = (UUID) r.get("id");
            BigDecimal qRes = (BigDecimal) r.get("qty_reserved");
            BigDecimal qFul = (BigDecimal) r.get("qty_fulfilled");
            BigDecimal rem = qRes.subtract(qFul);
            if (rem.signum() > 0) {
                jdbc.update("""
                        update inv.stock_balance
                           set qty_reserved = qty_reserved - ?, updated_at = ?
                         where warehouse_id = ? and bin_key = ? and item_id = ? and lot_key = ? and inventory_class = ?""",
                        rem, Timestamp.from(now), r.get("warehouse_id"), r.get("bin_key"), r.get("item_id"),
                        r.get("lot_key"), r.get("inventory_class"));
            }
            if (qFul.signum() > 0) {
                jdbc.update("""
                        update inv.reservation
                           set qty_reserved = qty_fulfilled, status = 'RELEASED', released_at = ?, release_reason = ?,
                               updated_by = ?, updated_at = ?
                         where id = ?""", Timestamp.from(now), reason, actorId, Timestamp.from(now), resId);
            } else {
                jdbc.update("""
                        update inv.reservation
                           set status = 'RELEASED', released_at = ?, release_reason = ?, updated_by = ?, updated_at = ?
                         where id = ?""", Timestamp.from(now), reason, actorId, Timestamp.from(now), resId);
            }
        }
        return rows.size();
    }

    @Transactional(readOnly = true)
    public PageResult listForSource(String sourceDocType, UUID sourceDocId, int page, int size) {
        int clampedSize = clampSize(size);
        int clampedPage = Math.max(0, page);
        MapSqlParameterSource p = new MapSqlParameterSource()
                .addValue("docType", sourceDocType)
                .addValue("docId", sourceDocId)
                .addValue("limit", clampedSize)
                .addValue("offset", (long) clampedPage * clampedSize);
        long total = namedJdbc.queryForObject("""
                select count(*) from inv.reservation r
                 where r.source_doc_type = :docType and r.source_doc_id = :docId""", p, Long.class);
        List<ReservationView> rows = namedJdbc.query(selectColumns() + """

                 where r.source_doc_type = :docType and r.source_doc_id = :docId
                 order by r.created_at desc, r.id
                 limit :limit offset :offset""", p, (rs, n) -> mapRow(rs));
        return new PageResult(rows, total);
    }

    @Transactional(readOnly = true)
    public PageResult listScoped(UUID factoryId, UUID warehouseId, UUID itemId, String status, UUID sourceDocId, int page, int size) {
        int clampedSize = clampSize(size);
        int clampedPage = Math.max(0, page);
        MapSqlParameterSource p = new MapSqlParameterSource()
                .addValue("limit", clampedSize)
                .addValue("offset", (long) clampedPage * clampedSize);
        List<String> where = new ArrayList<>();
        where.add(scopeSql("r", p));
        if (factoryId != null) {
            where.add("r.factory_id = :factoryId");
            p.addValue("factoryId", factoryId);
        }
        if (warehouseId != null) {
            where.add("r.warehouse_id = :warehouseId");
            p.addValue("warehouseId", warehouseId);
        }
        if (itemId != null) {
            where.add("r.item_id = :itemId");
            p.addValue("itemId", itemId);
        }
        if (status != null && !status.isBlank()) {
            where.add("r.status = :status");
            p.addValue("status", status.trim().toUpperCase());
        }
        if (sourceDocId != null) {
            where.add("r.source_doc_id = :sourceDocId");
            p.addValue("sourceDocId", sourceDocId);
        }
        String predicate = String.join(" and ", where);
        long total = namedJdbc.queryForObject("select count(*) from inv.reservation r where " + predicate, p, Long.class);
        List<ReservationView> rows = namedJdbc.query(selectColumns() + " where " + predicate + """

                 order by r.created_at desc, r.id
                 limit :limit offset :offset""", p, (rs, n) -> mapRow(rs));
        return new PageResult(rows, total);
    }

    private List<ReservationView> loadByIds(List<UUID> ids) {
        MapSqlParameterSource p = new MapSqlParameterSource("ids", ids);
        return namedJdbc.query(selectColumns() + " where r.id in (:ids) order by r.created_at, r.id", p, (rs, n) -> mapRow(rs));
    }

    private static String selectColumns() {
        return """
                select r.id, r.factory_id, r.warehouse_id, r.bin_id, r.item_id, i.code item_code, i.name item_name,
                       i.base_uom, r.lot_id, l.lot_no, l.expires_at lot_expires_at, r.inventory_class,
                       r.qty_reserved, r.qty_fulfilled,
                       case when r.status in ('ACTIVE','PARTIAL') then (r.qty_reserved - r.qty_fulfilled) else 0 end qty_remaining,
                       r.status, r.source_doc_type, r.source_doc_id, r.source_line_id, r.created_at, r.released_at, r.release_reason
                  from inv.reservation r
                  join item.item i on i.id = r.item_id
                  left join inv.lot l on l.id = r.lot_id""";
    }

    private static ReservationView mapRow(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new ReservationView(
                rs.getObject("id", UUID.class),
                rs.getObject("factory_id", UUID.class),
                rs.getObject("warehouse_id", UUID.class),
                rs.getObject("bin_id", UUID.class),
                rs.getObject("item_id", UUID.class),
                rs.getString("item_code"),
                rs.getString("item_name"),
                rs.getString("base_uom"),
                rs.getObject("lot_id", UUID.class),
                rs.getString("lot_no"),
                instant(rs.getTimestamp("lot_expires_at")),
                rs.getString("inventory_class"),
                rs.getBigDecimal("qty_reserved"),
                rs.getBigDecimal("qty_fulfilled"),
                rs.getBigDecimal("qty_remaining"),
                rs.getString("status"),
                rs.getString("source_doc_type"),
                rs.getObject("source_doc_id", UUID.class),
                rs.getObject("source_line_id", UUID.class),
                instant(rs.getTimestamp("created_at")),
                instant(rs.getTimestamp("released_at")),
                rs.getString("release_reason"));
    }

    private String scopeSql(String alias, MapSqlParameterSource p) {
        ScopeContext ctx = scope.current();
        Set<UUID> factories = ctx.factoryIds("INV_VIEW");
        Set<UUID> warehouses = ctx.warehouseIds("INV_VIEW");
        List<String> parts = new ArrayList<>();
        if (!factories.isEmpty()) {
            parts.add(alias + ".factory_id in (:scopeFactories)");
            p.addValue("scopeFactories", factories);
        }
        if (!warehouses.isEmpty()) {
            parts.add(alias + ".warehouse_id in (:scopeWarehouses)");
            p.addValue("scopeWarehouses", warehouses);
        }
        return parts.isEmpty() ? "1 = 0" : "(" + String.join(" or ", parts) + ")";
    }

    private static int clampSize(int size) {
        return Math.max(1, Math.min(200, size));
    }

    private static Instant instant(Timestamp t) {
        return t == null ? null : t.toInstant();
    }
}
