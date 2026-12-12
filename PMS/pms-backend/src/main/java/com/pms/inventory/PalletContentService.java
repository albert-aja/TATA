package com.pms.inventory;

import com.pms.item.ItemInfo;
import com.pms.item.ItemQuery;
import com.pms.platform.audit.AuditService;
import com.pms.platform.web.BusinessRuleException;
import com.pms.platform.web.ConflictException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Replaces the set of stock lines a pallet carries, keeping the overlay consistent with the balances at the pallet's location. */
@Service
@Transactional
class PalletContentService {

    private static final UUID NIL = InventoryPostingService.NIL;

    private final PalletService pallets;
    private final JdbcTemplate jdbc;
    private final ItemQuery items;
    private final AuditService audit;

    PalletContentService(PalletService pallets, JdbcTemplate jdbc, ItemQuery items, AuditService audit) {
        this.pallets = pallets;
        this.jdbc = jdbc;
        this.items = items;
        this.audit = audit;
    }

    private record Line(ItemInfo item, UUID lotId, InventoryClass cls, BigDecimal qty, List<String> serials) {
        String key() { return item.id() + "|" + (lotId == null ? NIL : lotId) + "|" + cls; }
    }

    PalletResponse replace(UUID palletId, PalletContentsRequest req) {
        Pallet p = pallets.lock(palletId);
        pallets.require(p.getFactoryId(), p.getWarehouseId(), PalletService.MANAGE);
        if (!"OPEN".equals(p.getStatus())) {
            throw new ConflictException("Only an open pallet can be changed");
        }
        if (pallets.hasOpenTask(palletId)) {
            throw new ConflictException("The pallet has an open putaway task");
        }
        List<PalletContentRequest> requested = req.lines() == null ? List.of() : req.lines();
        if (requested.stream().mapToInt(r -> r.serials() == null ? 0 : r.serials().size()).sum() > 5000) {
            throw new BusinessRuleException("At most 5000 serial numbers fit on one pallet change");
        }
        List<Line> lines = parse(p, requested);
        UUID binKey = p.getBinId() == null ? NIL : p.getBinId();

        // Lock the balance rows in key order so two pallets competing for the same stock serialize instead of both passing the check.
        List<Line> ordered = new ArrayList<>(lines);
        ordered.sort(Comparator.comparing((Line l) -> l.item().id()).thenComparing(l -> l.lotId() == null ? NIL : l.lotId()).thenComparing(l -> l.cls().name()));
        for (Line l : ordered) {
            UUID lotKey = l.lotId() == null ? NIL : l.lotId();
            List<BigDecimal> onHand = jdbc.queryForList("""
                    select qty_on_hand from inv.stock_balance
                     where warehouse_id = ? and bin_key = ? and item_id = ? and lot_key = ? and inventory_class = ? for update""", BigDecimal.class,
                    p.getWarehouseId(), binKey, l.item().id(), lotKey, l.cls().name());
            BigDecimal other = jdbc.queryForObject("""
                    select coalesce(sum(c.qty), 0) from inv.pallet_content c join inv.pallet pl on pl.id = c.pallet_id
                     where pl.id <> ? and pl.warehouse_id = ? and coalesce(pl.bin_id, ?::uuid) = ? and c.item_id = ? and c.lot_key = ? and c.inventory_class = ?""",
                    BigDecimal.class, p.getId(), p.getWarehouseId(), NIL, binKey, l.item().id(), lotKey, l.cls().name());
            BigDecimal free = (onHand.isEmpty() ? BigDecimal.ZERO : onHand.get(0)).subtract(other);
            if (l.qty().compareTo(free) > 0) {
                throw new BusinessRuleException(l.item().code() + ": only " + free.max(BigDecimal.ZERO).stripTrailingZeros().toPlainString() + " " + l.item().baseUom()
                        + " is available at this location (not already on another pallet)");
            }
        }
        // Re-check serials now that the balance rows are locked: two edits claiming the same serial serialize on its stock key,
        // so the second one sees the first one's committed claim (the check in parse() alone ran before any lock).
        for (Line l : lines) {
            for (String sn : l.serials()) {
                if (jdbc.queryForObject("select count(*) from inv.pallet_content where pallet_id <> ? and item_id = ? and ? = any(serials)", Integer.class, p.getId(), l.item().id(), sn) > 0) {
                    throw new BusinessRuleException(l.item().code() + ": serial number " + sn + " is already on another pallet");
                }
            }
        }
        PalletResponse before = pallets.toResponse(p);
        jdbc.update("delete from inv.pallet_content where pallet_id = ?", palletId);
        for (Line l : lines) {
            jdbc.update("""
                    insert into inv.pallet_content(id, pallet_id, item_id, lot_id, lot_key, inventory_class, qty, serials) values (?, ?, ?, ?, ?, ?, ?, ?)""",
                    UUID.randomUUID(), palletId, l.item().id(), l.lotId(), l.lotId() == null ? NIL : l.lotId(), l.cls().name(), l.qty(),
                    l.serials().isEmpty() ? null : l.serials().toArray(new String[0]));
        }
        PalletResponse after = pallets.toResponse(p);
        audit.record("PALLET_CONTENTS_CHANGED", "pallet", palletId, p.getFactoryId(), before, after);
        return after;
    }

    private List<Line> parse(Pallet p, List<PalletContentRequest> reqs) {
        List<Line> out = new ArrayList<>();
        Set<String> keys = new HashSet<>();
        Set<String> serialsSeen = new HashSet<>();
        int no = 1;
        for (PalletContentRequest r : reqs) {
            try {
                out.add(parseLine(p, r, keys, serialsSeen));
            } catch (BusinessRuleException e) {
                throw new BusinessRuleException("Line " + no + ": " + e.getMessage());
            }
            no++;
        }
        return out;
    }

    private Line parseLine(Pallet p, PalletContentRequest r, Set<String> keys, Set<String> serialsSeen) {
        ItemInfo item = items.find(r.itemId()).orElseThrow(() -> new BusinessRuleException("Item not found"));
        if (!items.isActiveInFactory(item.id(), p.getFactoryId())) {
            throw new BusinessRuleException("Item " + item.code() + " is not active in this factory");
        }
        if (r.qty().signum() <= 0) {
            throw new BusinessRuleException("The quantity must be greater than zero (in " + item.baseUom() + ")");
        }
        InventoryClass cls;
        try {
            cls = r.inventoryClass() == null || r.inventoryClass().isBlank() ? InventoryClass.RAW : InventoryClass.valueOf(r.inventoryClass().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new BusinessRuleException("Unknown inventory class " + r.inventoryClass());
        }
        if (cls == InventoryClass.IN_TRANSIT_OUT) {
            throw new BusinessRuleException("Stock in transit cannot be put on a pallet");
        }
        boolean hasLot = r.lotId() != null || (r.lotNo() != null && !r.lotNo().isBlank());
        UUID lotId = null;
        if (item.lotTracked()) {
            if (!hasLot) throw new BusinessRuleException(item.code() + " is lot tracked: a lot is required");
            List<UUID> found = r.lotId() != null
                    ? jdbc.queryForList("select id from inv.lot where id = ? and item_id = ?", UUID.class, r.lotId(), item.id())
                    : jdbc.queryForList("select id from inv.lot where item_id = ? and lot_no = ?", UUID.class, item.id(), r.lotNo().trim());
            if (found.isEmpty()) throw new BusinessRuleException("The lot does not exist for " + item.code());
            lotId = found.get(0);
        } else if (hasLot) {
            throw new BusinessRuleException(item.code() + " is not lot tracked: remove the lot");
        }
        List<String> serials = r.serials() == null ? List.of() : r.serials().stream().map(s -> s == null ? "" : s.trim()).toList();
        if (item.serialTracked()) {
            if (r.qty().stripTrailingZeros().scale() > 0) throw new BusinessRuleException("A serial tracked item can only be counted in whole units");
            if (r.qty().compareTo(BigDecimal.valueOf(serials.size())) != 0) throw new BusinessRuleException("Quantity " + r.qty().stripTrailingZeros().toPlainString() + " does not match " + serials.size() + " serial number(s)");
            for (String sn : serials) {
                if (sn.isEmpty()) throw new BusinessRuleException("Serial numbers must not be blank");
                if (!serialsSeen.add(item.id() + "|" + sn)) throw new BusinessRuleException("Serial number " + sn + " appears more than once");
                checkSerial(p, item, lotId, cls, sn);
            }
        } else if (!serials.isEmpty()) {
            throw new BusinessRuleException(item.code() + " is not serial tracked: remove the serial numbers");
        }
        Line line = new Line(item, lotId, cls, r.qty(), serials);
        if (!keys.add(line.key())) {
            throw new BusinessRuleException("The same item, lot and class appears twice; combine the quantities");
        }
        return line;
    }

    /** A serial can ride on this pallet only if it is IN_STOCK right here (same bin, lot, class) and on no other pallet. */
    private void checkSerial(Pallet p, ItemInfo item, UUID lotId, InventoryClass cls, String serial) {
        var rows = jdbc.queryForList("select status, warehouse_id, bin_id, lot_id, inventory_class from inv.serial_unit where item_id = ? and serial_no = ?", item.id(), serial);
        boolean here = !rows.isEmpty() && "IN_STOCK".equals(rows.get(0).get("status")) && p.getWarehouseId().equals(rows.get(0).get("warehouse_id"))
                && java.util.Objects.equals(p.getBinId(), rows.get(0).get("bin_id")) && java.util.Objects.equals(lotId, rows.get(0).get("lot_id"))
                && cls.name().equals(rows.get(0).get("inventory_class"));
        if (!here) {
            throw new BusinessRuleException("Serial number " + serial + " is not in stock at this pallet's location");
        }
        boolean elsewhere = jdbc.queryForObject("select count(*) from inv.pallet_content where pallet_id <> ? and item_id = ? and ? = any(serials)", Integer.class, p.getId(), item.id(), serial) > 0;
        if (elsewhere) {
            throw new BusinessRuleException("Serial number " + serial + " is already on another pallet");
        }
    }
}
