package com.pms.inventory;

import com.pms.item.ItemInfo;
import com.pms.item.ItemQuery;
import com.pms.item.UomService;
import com.pms.platform.audit.AuditablePrincipal;
import com.pms.platform.scope.LocationDirectory;
import com.pms.platform.scope.ScopeCatalog;
import com.pms.platform.web.BusinessRuleException;
import com.pms.platform.web.NotFoundException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The only writer of inv.stock_ledger and inv.stock_balance. Every posting joins the caller's transaction:
 * if anything fails the whole business operation rolls back, so the ledger and the balances can never disagree.
 */
@Service
public class InventoryPostingService {

    static final UUID NIL = new UUID(0L, 0L);
    private static final int SCALE = 4;

    private final JdbcTemplate jdbc;
    private final ItemQuery items;
    private final UomService uoms;
    private final ScopeCatalog catalog;
    private final LocationDirectory locations;
    private final Clock clock;

    InventoryPostingService(JdbcTemplate jdbc, ItemQuery items, UomService uoms, ScopeCatalog catalog, LocationDirectory locations, Clock clock) {
        this.jdbc = jdbc;
        this.items = items;
        this.uoms = uoms;
        this.catalog = catalog;
        this.locations = locations;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public PostingResult post(PostingCommand c) {
        return doPost(c, null, false);
    }

    /** Posts the opposite of an earlier entry. Idempotent per original entry; a reversal cannot itself be reversed. */
    @Transactional(propagation = Propagation.MANDATORY)
    public PostingResult reverse(UUID ledgerId, UUID commandId, String reason) {
        var rows = jdbc.queryForList("""
                select factory_id, warehouse_id, bin_id, item_id, lot_id, inventory_class, qty_delta_base, reverses_ledger_id
                  from inv.stock_ledger where id = ?""", ledgerId);
        if (rows.isEmpty()) {
            throw new NotFoundException("Ledger entry not found");
        }
        var row = rows.get(0);
        if (row.get("reverses_ledger_id") != null) {
            throw new BusinessRuleException("A reversal cannot be reversed");
        }
        BigDecimal base = (BigDecimal) row.get("qty_delta_base");
        UUID itemId = (UUID) row.get("item_id");
        ItemInfo item = items.find(itemId).orElseThrow(() -> new BusinessRuleException("Item not found"));
        UUID lotId = (UUID) row.get("lot_id");
        PostingCommand cmd = new PostingCommand((UUID) row.get("factory_id"), (UUID) row.get("warehouse_id"), (UUID) row.get("bin_id"), itemId,
                InventoryClass.valueOf((String) row.get("inventory_class")), base.signum() > 0 ? MovementKind.ADJUST_OUT : MovementKind.ADJUST_IN,
                base.negate(), item.baseUom(), lotId == null ? null : new LotSpec(null, lotId, null, null), null,
                "REVERSAL", ledgerId, "1", commandId, null);
        return doPost(cmd, ledgerId, true);
    }

    // ------------------------------------------------------------------------------------------------------------
    private PostingResult doPost(PostingCommand c, UUID reverses, boolean reversal) {
        if (c.qty() == null || c.qty().signum() == 0) {
            throw new BusinessRuleException("Quantity must not be zero");
        }
        MovementKind.Direction dir = c.kind().direction();
        if ((dir == MovementKind.Direction.IN && c.qty().signum() < 0) || (dir == MovementKind.Direction.OUT && c.qty().signum() > 0)) {
            throw new BusinessRuleException(c.kind() + " needs a " + (dir == MovementKind.Direction.IN ? "positive" : "negative") + " quantity");
        }
        UUID warehouseFactory = catalog.factoryOfWarehouse(c.warehouseId()).orElseThrow(() -> new BusinessRuleException("Warehouse not found"));
        if (!warehouseFactory.equals(c.factoryId())) {
            throw new BusinessRuleException("The warehouse does not belong to this factory");
        }
        if (c.binId() != null && !locations.warehouseOfBin(c.binId()).map(c.warehouseId()::equals).orElse(false)) {
            throw new BusinessRuleException("The bin does not belong to this warehouse");
        }
        ItemInfo item = items.find(c.itemId()).orElseThrow(() -> new BusinessRuleException("Item not found"));
        if (!reversal && !items.isActiveInFactory(c.itemId(), c.factoryId())) {
            throw new BusinessRuleException("The item is not active in this factory");
        }
        if (item.lotTracked() || item.serialTracked()) {
            throw new BusinessRuleException("Lot and serial tracked items are not supported yet");
        }
        String uom = c.uom() == null ? item.baseUom() : c.uom().toUpperCase();
        BigDecimal qtyBase = uoms.convert(c.itemId(), c.qty(), uom, item.baseUom(), SCALE);
        if (qtyBase.signum() == 0) {
            throw new BusinessRuleException("The quantity is too small to record in " + item.baseUom());
        }

        OffsetDateTime now = OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        UUID ledgerId = UUID.randomUUID();
        List<UUID> inserted = jdbc.queryForList("""
                insert into inv.stock_ledger(id, occurred_at, factory_id, warehouse_id, bin_id, item_id, lot_id, inventory_class, movement_kind,
                    qty_delta, uom, qty_delta_base, source_doc_type, source_doc_id, source_line_id, reverses_ledger_id, command_id, correlation_id, user_id)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                on conflict do nothing returning id""", UUID.class,
                ledgerId, now, c.factoryId(), c.warehouseId(), c.binId(), c.itemId(), null, c.inventoryClass().name(), c.kind().name(),
                c.qty(), uom, qtyBase, c.sourceDocType(), c.sourceDocId(), c.sourceLineId(), reverses, c.commandId(), c.correlationId(), currentUser());
        if (inserted.isEmpty()) {
            return duplicate(c, qtyBase);
        }

        UUID binKey = c.binId() == null ? NIL : c.binId();
        BigDecimal after;
        if (qtyBase.signum() > 0) {
            after = jdbc.queryForObject("""
                    insert into inv.stock_balance(factory_id, warehouse_id, bin_key, item_id, lot_key, inventory_class, bin_id, lot_id, qty_on_hand, updated_at)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    on conflict (warehouse_id, bin_key, item_id, lot_key, inventory_class)
                    do update set qty_on_hand = inv.stock_balance.qty_on_hand + excluded.qty_on_hand, updated_at = excluded.updated_at
                    returning qty_on_hand""", BigDecimal.class,
                    c.factoryId(), c.warehouseId(), binKey, c.itemId(), NIL, c.inventoryClass().name(), c.binId(), null, qtyBase, now);
        } else {
            List<BigDecimal> updated = jdbc.queryForList("""
                    update inv.stock_balance set qty_on_hand = qty_on_hand + ?, updated_at = ?
                     where warehouse_id = ? and bin_key = ? and item_id = ? and lot_key = ? and inventory_class = ? and qty_on_hand + ? >= 0
                    returning qty_on_hand""", BigDecimal.class,
                    qtyBase, now, c.warehouseId(), binKey, c.itemId(), NIL, c.inventoryClass().name(), qtyBase);
            if (updated.isEmpty()) {
                throw new BusinessRuleException("Insufficient stock for " + item.code() + " in this location");
            }
            after = updated.get(0);
        }
        return new PostingResult(ledgerId, false, qtyBase, after);
    }

    private PostingResult duplicate(PostingCommand c, BigDecimal qtyBase) {
        var rows = jdbc.queryForList("""
                select id, qty_delta_base from inv.stock_ledger
                 where (source_doc_type = ? and source_doc_id = ? and source_line_id = ? and movement_kind = ?)
                    or (?::uuid is not null and command_id = ?::uuid)
                 limit 1""", c.sourceDocType(), c.sourceDocId(), c.sourceLineId(), c.kind().name(), c.commandId(), c.commandId());
        if (rows.isEmpty()) {
            throw new IllegalStateException("Conflicting ledger entry vanished");
        }
        UUID binKey = c.binId() == null ? NIL : c.binId();
        List<BigDecimal> current = jdbc.queryForList("""
                select qty_on_hand from inv.stock_balance
                 where warehouse_id = ? and bin_key = ? and item_id = ? and lot_key = ? and inventory_class = ?""", BigDecimal.class,
                c.warehouseId(), binKey, c.itemId(), NIL, c.inventoryClass().name());
        return new PostingResult((UUID) rows.get(0).get("id"), true, (BigDecimal) rows.get(0).get("qty_delta_base"),
                current.isEmpty() ? BigDecimal.ZERO : current.get(0));
    }

    private static UUID currentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getPrincipal() instanceof AuditablePrincipal p ? p.auditId() : null;
    }
}
