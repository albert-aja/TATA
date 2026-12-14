package com.pms.inventory;

import com.pms.platform.scope.FactoryDirectory;
import com.pms.platform.scope.FactoryDirectory.FactoryRef;
import com.pms.platform.scope.ScopeContext;
import com.pms.platform.scope.ScopeGuard;
import com.pms.platform.web.BusinessRuleException;
import com.pms.platform.web.CsvExport;
import com.pms.platform.web.NotFoundException;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Operational inventory summary and dispatch summary reports (no pricing/valuation fields per A5). */
@Service
@Transactional(readOnly = true)
class InventoryReportService {

    private static final String INV_VIEW = "INV_VIEW";
    private static final String SHIP_VIEW = "SHIP_VIEW";
    private static final int MAX_HORIZON_DAYS = 366;

    private final NamedParameterJdbcTemplate named;
    private final ScopeGuard scope;
    private final FactoryDirectory factories;
    private final Clock clock;

    InventoryReportService(NamedParameterJdbcTemplate named, ScopeGuard scope, FactoryDirectory factories, Clock clock) {
        this.named = named;
        this.scope = scope;
        this.factories = factories;
        this.clock = clock;
    }

    InventoryReportResponse inventoryReport(UUID factoryId, String inventoryClass) {
        ScopeContext ctx = scope.current();
        if (factoryId != null && !ctx.can(INV_VIEW, factoryId)) {
            throw new NotFoundException("Factory not found");
        }
        MapSqlParameterSource params = new MapSqlParameterSource("now", Timestamp.from(clock.instant()));
        List<String> where = new ArrayList<>();
        where.add("b.qty_on_hand > 0");
        where.add(scopeSql("b", INV_VIEW, params));
        if (factoryId != null) {
            where.add("b.factory_id = :factoryId");
            params.addValue("factoryId", factoryId);
        }
        if (inventoryClass != null && !inventoryClass.isBlank()) {
            InventoryClass parsed;
            try {
                parsed = InventoryClass.valueOf(inventoryClass.trim().toUpperCase());
            } catch (IllegalArgumentException e) {
                throw new BusinessRuleException("Invalid inventory class: " + inventoryClass);
            }
            where.add("b.inventory_class = :inventoryClass");
            params.addValue("inventoryClass", parsed.name());
        }

        List<InventorySummaryRow> rows = named.query("""
                select b.factory_id,
                       b.item_id,
                       i.code as item_code,
                       i.name as item_name,
                       i.base_uom,
                       b.inventory_class,
                       coalesce(sum(b.qty_on_hand), 0) as on_hand_base,
                       coalesce(sum(b.qty_reserved), 0) as reserved_base,
                       coalesce(sum(case
                           when l.id is null or (l.status = 'AVAILABLE' and (l.expires_at is null or l.expires_at > :now))
                           then greatest(b.qty_on_hand - b.qty_reserved, 0)
                           else 0 end), 0) as available_base,
                       coalesce(sum(case when l.status = 'QUARANTINE' then b.qty_on_hand else 0 end), 0) as quarantined_base,
                       coalesce(sum(case when l.status = 'EXPIRED' or (l.expires_at is not null and l.expires_at <= :now) then b.qty_on_hand else 0 end), 0) as expired_base,
                       count(distinct b.lot_id) as lot_count
                  from inv.stock_balance b
                  join item.item i on i.id = b.item_id
                  left join inv.lot l on l.id = b.lot_id
                 where """ + String.join(" and ", where) + """
                 group by b.factory_id, b.item_id, i.code, i.name, i.base_uom, b.inventory_class
                 order by i.code, b.inventory_class, b.factory_id
                 limit 2000""",
                params,
                (rs, n) -> new InventorySummaryRow(
                        rs.getObject("factory_id", UUID.class),
                        rs.getObject("item_id", UUID.class),
                        rs.getString("item_code"),
                        rs.getString("item_name"),
                        rs.getString("base_uom"),
                        rs.getString("inventory_class"),
                        rs.getBigDecimal("on_hand_base"),
                        rs.getBigDecimal("reserved_base"),
                        rs.getBigDecimal("available_base"),
                        rs.getBigDecimal("quarantined_base"),
                        rs.getBigDecimal("expired_base"),
                        rs.getInt("lot_count")));

        BigDecimal totalOnHand = BigDecimal.ZERO;
        BigDecimal totalReserved = BigDecimal.ZERO;
        BigDecimal totalAvailable = BigDecimal.ZERO;
        BigDecimal totalQuarantined = BigDecimal.ZERO;
        BigDecimal totalExpired = BigDecimal.ZERO;
        for (InventorySummaryRow r : rows) {
            totalOnHand = totalOnHand.add(r.onHandBase());
            totalReserved = totalReserved.add(r.reservedBase());
            totalAvailable = totalAvailable.add(r.availableBase());
            totalQuarantined = totalQuarantined.add(r.quarantinedBase());
            totalExpired = totalExpired.add(r.expiredBase());
        }
        return new InventoryReportResponse(factoryId, totalOnHand, totalReserved, totalAvailable, totalQuarantined, totalExpired, rows);
    }

    ResponseEntity<byte[]> inventoryCsv(UUID factoryId, String inventoryClass) {
        InventoryReportResponse report = inventoryReport(factoryId, inventoryClass);
        List<String> headers = List.of(
                "Factory ID", "Item Code", "Item Name", "Base UoM", "Inventory Class",
                "On Hand", "Reserved", "Available", "Quarantined", "Expired", "Lot Count");
        List<List<Object>> rows = report.rows().stream()
                .map(r -> List.<Object>of(
                        r.factoryId(), r.itemCode(), r.itemName(), r.baseUom(), r.inventoryClass(),
                        r.onHandBase(), r.reservedBase(), r.availableBase(), r.quarantinedBase(), r.expiredBase(), r.lotCount()))
                .toList();
        return CsvExport.response("inventory-report.csv", headers, rows);
    }

    DispatchReportResponse dispatchReport(UUID factoryId, LocalDate from, LocalDate to) {
        ScopeContext ctx = scope.current();
        if (factoryId != null && !ctx.can(SHIP_VIEW, factoryId)) {
            throw new NotFoundException("Factory not found");
        }
        ZoneId zone = factoryZone(factoryId);
        LocalDate effectiveTo = to != null ? to : LocalDate.now(clock.withZone(zone));
        LocalDate effectiveFrom = from != null ? from : effectiveTo.minusDays(30);
        validateDateRange(effectiveFrom, effectiveTo);

        Instant fromStart = effectiveFrom.atStartOfDay(zone).toInstant();
        Instant toExclusive = effectiveTo.plusDays(1).atStartOfDay(zone).toInstant();

        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("fromStart", Timestamp.from(fromStart))
                .addValue("toExclusive", Timestamp.from(toExclusive));
        List<String> where = new ArrayList<>();
        where.add(scopeSql("s", SHIP_VIEW, params));
        where.add("s.created_at >= :fromStart");
        where.add("s.created_at < :toExclusive");
        if (factoryId != null) {
            where.add("s.factory_id = :factoryId");
            params.addValue("factoryId", factoryId);
        }
        String whereClause = String.join(" and ", where);

        List<DispatchBreakdownRow> breakdown = named.query("""
                select s.transfer_type,
                       s.status,
                       count(distinct s.id) as shipment_count,
                       coalesce(sum(sl.qty_base), 0) as dispatched_qty_base,
                       coalesce(sum(sl.received_qty_base), 0) as received_qty_base
                  from inv.shipment s
                  left join inv.shipment_line sl on sl.shipment_id = s.id
                 where """ + whereClause + """
                 group by s.transfer_type, s.status
                 order by s.transfer_type, s.status""",
                params,
                (rs, n) -> new DispatchBreakdownRow(
                        rs.getString("transfer_type"),
                        rs.getString("status"),
                        rs.getInt("shipment_count"),
                        rs.getBigDecimal("dispatched_qty_base"),
                        rs.getBigDecimal("received_qty_base")));

        Integer totalPallets = named.queryForObject("""
                select count(distinct sp.id)
                  from inv.shipment s
                  left join inv.shipment_pallet sp on sp.shipment_id = s.id
                 where """ + whereClause,
                params, Integer.class);

        int totalShipments = 0;
        int dispatchedShipments = 0;
        int closedShipments = 0;
        BigDecimal totalDispatchedQty = BigDecimal.ZERO;
        BigDecimal totalReceivedQty = BigDecimal.ZERO;
        Set<String> shippedStatuses = Set.of("DISPATCHED", "RECEIVED_PARTIAL", "RECEIVED_FULL", "CLOSED");

        for (DispatchBreakdownRow b : breakdown) {
            totalShipments += b.shipmentCount();
            if (shippedStatuses.contains(b.status())) {
                dispatchedShipments += b.shipmentCount();
                totalDispatchedQty = totalDispatchedQty.add(b.dispatchedQtyBase());
            }
            if ("CLOSED".equals(b.status())) {
                closedShipments += b.shipmentCount();
            }
            totalReceivedQty = totalReceivedQty.add(b.receivedQtyBase());
        }

        return new DispatchReportResponse(
                factoryId, effectiveFrom, effectiveTo,
                totalShipments, dispatchedShipments, closedShipments,
                totalPallets == null ? 0 : totalPallets,
                totalDispatchedQty, totalReceivedQty, breakdown);
    }

    ResponseEntity<byte[]> dispatchCsv(UUID factoryId, LocalDate from, LocalDate to) {
        DispatchReportResponse report = dispatchReport(factoryId, from, to);
        List<String> headers = List.of("Transfer Type", "Status", "Shipment Count", "Dispatched Qty Base", "Received Qty Base");
        List<List<Object>> rows = report.breakdown().stream()
                .map(r -> List.<Object>of(r.transferType(), r.status(), r.shipmentCount(), r.dispatchedQtyBase(), r.receivedQtyBase()))
                .toList();
        return CsvExport.response("dispatch-report.csv", headers, rows);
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

    private String scopeSql(String alias, String permission, MapSqlParameterSource params) {
        ScopeContext ctx = scope.current();
        Set<UUID> factoryIds = ctx.factoryIds(permission);
        Set<UUID> warehouseIds = ctx.warehouseIds(permission);
        List<String> parts = new ArrayList<>();
        if (!factoryIds.isEmpty()) {
            String key = "scopeFactories_" + alias;
            parts.add(alias + ".factory_id in (:" + key + ")");
            params.addValue(key, factoryIds);
        }
        if (!warehouseIds.isEmpty()) {
            String key = "scopeWarehouses_" + alias;
            parts.add(alias + ".warehouse_id in (:" + key + ")");
            params.addValue(key, warehouseIds);
        }
        return parts.isEmpty() ? "1 = 0" : "(" + String.join(" or ", parts) + ")";
    }

    private static void validateDateRange(LocalDate from, LocalDate to) {
        if (to.isBefore(from)) {
            throw new BusinessRuleException("End date cannot be before start date");
        }
        if (ChronoUnit.DAYS.between(from, to) > MAX_HORIZON_DAYS) {
            throw new BusinessRuleException("Date range cannot exceed " + MAX_HORIZON_DAYS + " days");
        }
    }
}
