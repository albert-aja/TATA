package com.pms.inventory;

import java.sql.Array;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
class InventoryTraceQueryService implements InventoryTraceQuery {

    private final NamedParameterJdbcTemplate jdbc;

    InventoryTraceQueryService(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<LotRef> findLotsByNo(String lotNo) {
        if (lotNo == null || lotNo.isBlank()) {
            return List.of();
        }
        return jdbc.query("""
                select id, item_id, lot_no, expires_at, origin, status
                  from inv.lot where lot_no = :lotNo order by created_at""",
                new MapSqlParameterSource("lotNo", lotNo.trim()),
                (rs, n) -> new LotRef(rs.getObject("id", UUID.class), rs.getObject("item_id", UUID.class),
                        rs.getString("lot_no"), instant(rs.getTimestamp("expires_at")),
                        rs.getString("origin"), rs.getString("status")));
    }

    @Override
    public Optional<LotRef> findLotById(UUID lotId) {
        if (lotId == null) {
            return Optional.empty();
        }
        return jdbc.query("""
                select id, item_id, lot_no, expires_at, origin, status
                  from inv.lot where id = :lotId""",
                new MapSqlParameterSource("lotId", lotId),
                (rs, n) -> new LotRef(rs.getObject("id", UUID.class), rs.getObject("item_id", UUID.class),
                        rs.getString("lot_no"), instant(rs.getTimestamp("expires_at")),
                        rs.getString("origin"), rs.getString("status"))).stream().findFirst();
    }

    @Override
    public List<SerialRef> findSerialsByNo(String serialNo) {
        if (serialNo == null || serialNo.isBlank()) {
            return List.of();
        }
        return jdbc.query("""
                select u.id, u.item_id, i.code item_code, u.serial_no, u.lot_id, l.lot_no, u.status,
                       u.factory_id, u.warehouse_id, u.bin_id
                  from inv.serial_unit u
                  join item.item i on i.id = u.item_id
                  left join inv.lot l on l.id = u.lot_id
                 where u.serial_no = :serialNo
                 order by i.code""",
                new MapSqlParameterSource("serialNo", serialNo.trim()),
                (rs, n) -> new SerialRef(rs.getObject("id", UUID.class), rs.getObject("item_id", UUID.class),
                        rs.getString("item_code"), rs.getString("serial_no"), rs.getObject("lot_id", UUID.class),
                        rs.getString("lot_no"), rs.getString("status"), rs.getObject("factory_id", UUID.class),
                        rs.getObject("warehouse_id", UUID.class), rs.getObject("bin_id", UUID.class)));
    }

    @Override
    public Optional<SerialRef> findSerialById(UUID serialId) {
        if (serialId == null) {
            return Optional.empty();
        }
        return jdbc.query("""
                select u.id, u.item_id, i.code item_code, u.serial_no, u.lot_id, l.lot_no, u.status,
                       u.factory_id, u.warehouse_id, u.bin_id
                  from inv.serial_unit u
                  join item.item i on i.id = u.item_id
                  left join inv.lot l on l.id = u.lot_id
                 where u.id = :serialId""",
                new MapSqlParameterSource("serialId", serialId),
                (rs, n) -> new SerialRef(rs.getObject("id", UUID.class), rs.getObject("item_id", UUID.class),
                        rs.getString("item_code"), rs.getString("serial_no"), rs.getObject("lot_id", UUID.class),
                        rs.getString("lot_no"), rs.getString("status"), rs.getObject("factory_id", UUID.class),
                        rs.getObject("warehouse_id", UUID.class), rs.getObject("bin_id", UUID.class))).stream().findFirst();
    }

    @Override
    public Optional<PalletDetail> findPalletByCode(String code, Set<UUID> visibleFactories) {
        if (code == null || code.isBlank() || visibleFactories == null || visibleFactories.isEmpty()) {
            return Optional.empty();
        }
        List<PalletSummary> pallets = jdbc.query("""
                select id, code, factory_id, warehouse_id, bin_id, status
                  from inv.pallet where code = :code and factory_id in (:factories)""",
                new MapSqlParameterSource("code", code.trim()).addValue("factories", visibleFactories),
                (rs, n) -> new PalletSummary(rs.getObject("id", UUID.class), rs.getString("code"),
                        rs.getObject("factory_id", UUID.class), rs.getObject("warehouse_id", UUID.class),
                        rs.getObject("bin_id", UUID.class), rs.getString("status")));
        return loadPalletDetail(pallets);
    }

    @Override
    public Optional<PalletDetail> findPalletById(UUID palletId, Set<UUID> visibleFactories) {
        if (palletId == null || visibleFactories == null || visibleFactories.isEmpty()) {
            return Optional.empty();
        }
        List<PalletSummary> pallets = jdbc.query("""
                select id, code, factory_id, warehouse_id, bin_id, status
                  from inv.pallet where id = :palletId and factory_id in (:factories)""",
                new MapSqlParameterSource("palletId", palletId).addValue("factories", visibleFactories),
                (rs, n) -> new PalletSummary(rs.getObject("id", UUID.class), rs.getString("code"),
                        rs.getObject("factory_id", UUID.class), rs.getObject("warehouse_id", UUID.class),
                        rs.getObject("bin_id", UUID.class), rs.getString("status")));
        return loadPalletDetail(pallets);
    }

    private Optional<PalletDetail> loadPalletDetail(List<PalletSummary> pallets) {
        if (pallets.isEmpty()) {
            return Optional.empty();
        }
        PalletSummary summary = pallets.get(0);
        List<PalletLine> lines = jdbc.query("""
                select c.item_id, c.lot_id, l.lot_no, c.inventory_class, c.qty, c.serials
                  from inv.pallet_content c
                  left join inv.lot l on l.id = c.lot_id
                 where c.pallet_id = :palletId""",
                new MapSqlParameterSource("palletId", summary.palletId()),
                (rs, n) -> {
                    Array arr = rs.getArray("serials");
                    List<String> serials = arr == null ? List.of() : Arrays.asList((String[]) arr.getArray());
                    return new PalletLine(rs.getObject("item_id", UUID.class), rs.getObject("lot_id", UUID.class),
                            rs.getString("lot_no"), rs.getString("inventory_class"), rs.getBigDecimal("qty"), serials);
                });
        return Optional.of(new PalletDetail(summary, lines));
    }

    @Override
    public Map<UUID, List<PalletSummary>> palletsForLots(Collection<UUID> lotIds, Set<UUID> visibleFactories) {
        if (lotIds == null || lotIds.isEmpty() || visibleFactories == null || visibleFactories.isEmpty()) {
            return Map.of();
        }
        Map<UUID, List<PalletSummary>> result = new HashMap<>();
        jdbc.query("""
                select distinct c.lot_id, p.id, p.code, p.factory_id, p.warehouse_id, p.bin_id, p.status
                  from inv.pallet_content c
                  join inv.pallet p on p.id = c.pallet_id
                 where c.lot_id in (:lotIds) and p.factory_id in (:factories)
                 order by p.code""",
                new MapSqlParameterSource("lotIds", lotIds).addValue("factories", visibleFactories),
                rs -> {
                    UUID lotId = rs.getObject("lot_id", UUID.class);
                    PalletSummary summary = new PalletSummary(rs.getObject("id", UUID.class), rs.getString("code"),
                            rs.getObject("factory_id", UUID.class), rs.getObject("warehouse_id", UUID.class),
                            rs.getObject("bin_id", UUID.class), rs.getString("status"));
                    result.computeIfAbsent(lotId, k -> new ArrayList<>()).add(summary);
                });
        return result;
    }

    @Override
    public List<PalletSummary> palletsForSerial(String serialNo, Set<UUID> visibleFactories) {
        if (serialNo == null || serialNo.isBlank() || visibleFactories == null || visibleFactories.isEmpty()) {
            return List.of();
        }
        return jdbc.query("""
                select distinct p.id, p.code, p.factory_id, p.warehouse_id, p.bin_id, p.status
                  from inv.pallet_content c
                  join inv.pallet p on p.id = c.pallet_id
                 where :serialNo = any(c.serials) and p.factory_id in (:factories)
                 order by p.code""",
                new MapSqlParameterSource("serialNo", serialNo.trim()).addValue("factories", visibleFactories),
                (rs, n) -> new PalletSummary(rs.getObject("id", UUID.class), rs.getString("code"),
                        rs.getObject("factory_id", UUID.class), rs.getObject("warehouse_id", UUID.class),
                        rs.getObject("bin_id", UUID.class), rs.getString("status")));
    }

    @Override
    public List<LotStockLocation> findLotStockLocations(Collection<UUID> lotIds, Set<UUID> visibleFactories) {
        if (lotIds == null || lotIds.isEmpty() || visibleFactories == null || visibleFactories.isEmpty()) {
            return List.of();
        }
        return jdbc.query("""
                select b.factory_id, b.warehouse_id, b.bin_id, b.item_id, b.lot_id, l.lot_no, b.inventory_class, b.qty_on_hand
                  from inv.stock_balance b
                  join inv.lot l on l.id = b.lot_id
                 where b.lot_id in (:lotIds)
                   and b.factory_id in (:factories)
                   and b.qty_on_hand > 0
                 order by b.factory_id, b.warehouse_id, l.lot_no""",
                new MapSqlParameterSource("lotIds", lotIds).addValue("factories", visibleFactories),
                (rs, n) -> new LotStockLocation(
                        rs.getObject("factory_id", UUID.class),
                        rs.getObject("warehouse_id", UUID.class),
                        rs.getObject("bin_id", UUID.class),
                        rs.getObject("item_id", UUID.class),
                        rs.getObject("lot_id", UUID.class),
                        rs.getString("lot_no"),
                        rs.getString("inventory_class"),
                        rs.getBigDecimal("qty_on_hand")));
    }

    private static Instant instant(Timestamp t) {
        return t == null ? null : t.toInstant();
    }
}
