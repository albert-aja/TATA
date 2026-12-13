package com.pms.inventory;

import com.pms.item.ItemInfo;
import com.pms.item.ItemQuery;
import com.pms.item.UomService;
import com.pms.platform.audit.AuditService;
import com.pms.platform.audit.AuditablePrincipal;
import com.pms.platform.scope.LocationDirectory;
import com.pms.platform.scope.ScopeCatalog;
import com.pms.platform.scope.ScopeGuard;
import com.pms.platform.web.BusinessRuleException;
import com.pms.platform.web.ConflictException;
import com.pms.platform.web.NotFoundException;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The only writer of inv.stock_ledger, inv.stock_balance, inv.lot and inv.serial_unit. Every posting joins the caller's
 * transaction: if anything fails the whole business operation rolls back, so ledger, balances, lots and serials can
 * never disagree.
 */
@Service
public class InventoryPostingService {

    static final UUID NIL = new UUID(0L, 0L);
    private static final int SCALE = 4;
    private static final Set<MovementKind> OPERATIONAL_OUT_KINDS = Set.of(
            MovementKind.ISSUE_TO_WO, MovementKind.CONSUME, MovementKind.TRANSFER_OUT, MovementKind.DISPATCH_OUT);

    private final JdbcTemplate jdbc;
    private final ItemQuery items;
    private final UomService uoms;
    private final ScopeCatalog catalog;
    private final LocationDirectory locations;
    private final ScopeGuard scope;
    private final AuditService audit;
    private final Clock clock;

    InventoryPostingService(JdbcTemplate jdbc, ItemQuery items, UomService uoms, ScopeCatalog catalog, LocationDirectory locations,
                            ScopeGuard scope, AuditService audit, Clock clock) {
        this.jdbc = jdbc;
        this.items = items;
        this.uoms = uoms;
        this.catalog = catalog;
        this.locations = locations;
        this.scope = scope;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public PostingResult post(PostingCommand c) {
        return doPost(c, null, false);
    }

    /** Posts the opposite of an earlier entry. Idempotent per original entry; a reversal cannot itself be reversed. */
    @Transactional(propagation = Propagation.MANDATORY)
    public PostingResult reverse(UUID ledgerId, UUID commandId, String reason) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                select factory_id, warehouse_id, bin_id, item_id, lot_id, inventory_class, qty_delta_base, reverses_ledger_id
                  from inv.stock_ledger where id = ?""", ledgerId);
        if (rows.isEmpty()) {
            throw new NotFoundException("Ledger entry not found");
        }
        Map<String, Object> row = rows.get(0);
        if (row.get("reverses_ledger_id") != null) {
            throw new BusinessRuleException("A reversal cannot be reversed");
        }
        BigDecimal base = (BigDecimal) row.get("qty_delta_base");
        UUID itemId = (UUID) row.get("item_id");
        ItemInfo item = items.find(itemId).orElseThrow(() -> new BusinessRuleException("Item not found"));
        UUID lotId = (UUID) row.get("lot_id");
        List<String> serials = jdbc.queryForList("""
                select u.serial_no from inv.stock_ledger_serial ls join inv.serial_unit u on u.id = ls.serial_unit_id
                 where ls.ledger_id = ? order by u.serial_no""", String.class, ledgerId);
        PostingCommand cmd = new PostingCommand((UUID) row.get("factory_id"), (UUID) row.get("warehouse_id"), (UUID) row.get("bin_id"), itemId,
                InventoryClass.valueOf((String) row.get("inventory_class")), base.signum() > 0 ? MovementKind.ADJUST_OUT : MovementKind.ADJUST_IN,
                base.negate(), item.baseUom(), lotId == null ? null : new LotSpec(null, lotId, null, null), serials.isEmpty() ? null : serials,
                "REVERSAL", ledgerId, "1", commandId, null);
        return doPost(cmd, ledgerId, true);
    }

    // ------------------------------------------------------------------------------------------------------------
    /** Checks everything a posting would check, without touching stock, lots or serials (used when a document is saved, not only when it is posted). */
    @Transactional(propagation = Propagation.MANDATORY)
    public void validate(PostingCommand c) {
        ItemInfo item = checkBasics(c);
        String uom = c.uom() == null ? item.baseUom() : c.uom().toUpperCase();
        BigDecimal qtyBase = uoms.convert(c.itemId(), c.qty(), uom, item.baseUom(), SCALE);
        List<String> serials = checkContent(c, item, qtyBase, false);
        checkLotExists(item, c, qtyBase.signum() > 0, false);
        if (qtyBase.signum() > 0) {
            for (String serial : serials) { // read-only twin of applySerials: a serial that is already known (and not removed) cannot be received again
                List<String> status = jdbc.queryForList("select status from inv.serial_unit where item_id = ? and serial_no = ?", String.class, item.id(), serial);
                if (!status.isEmpty() && !"ADJUSTED_OUT".equals(status.get(0))) {
                    throw new BusinessRuleException("Serial number " + serial + " already exists for " + item.code());
                }
            }
        }
    }

    private PostingResult doPost(PostingCommand c, UUID reverses, boolean reversal) {
        ItemInfo item = checkBasics(c);
        String uom = c.uom() == null ? item.baseUom() : c.uom().toUpperCase();
        BigDecimal qtyBase = uoms.convert(c.itemId(), c.qty(), uom, item.baseUom(), SCALE);

        // A retry is answered from the ledger before anything else is checked or created (idempotent even if the item changed since).
        List<Map<String, Object>> existing = findExisting(c);
        if (!existing.isEmpty()) {
            return duplicateOf(c, existing, qtyBase);
        }
        List<String> serials = checkContent(c, item, qtyBase, reversal);

        OffsetDateTime now = OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        UUID lotId = item.lotTracked() ? resolveLot(item, c, qtyBase.signum() > 0, reversal, now) : null;

        UUID ledgerId = UUID.randomUUID();
        List<UUID> inserted = jdbc.queryForList("""
                insert into inv.stock_ledger(id, occurred_at, factory_id, warehouse_id, bin_id, item_id, lot_id, inventory_class, movement_kind,
                    qty_delta, uom, qty_delta_base, source_doc_type, source_doc_id, source_line_id, reverses_ledger_id, command_id, correlation_id, user_id)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                on conflict do nothing returning id""", UUID.class,
                ledgerId, now, c.factoryId(), c.warehouseId(), c.binId(), c.itemId(), lotId, c.inventoryClass().name(), c.kind().name(),
                c.qty(), uom, qtyBase, c.sourceDocType(), c.sourceDocId(), c.sourceLineId(), reverses, c.commandId(), c.correlationId(), currentUser());
        if (inserted.isEmpty()) {
            return duplicateOf(c, findExisting(c), qtyBase);
        }

        if (!serials.isEmpty()) {
            applySerials(item, c, lotId, serials.stream().sorted().toList(), qtyBase.signum() > 0, ledgerId);
        }

        UUID binKey = c.binId() == null ? NIL : c.binId();
        UUID lotKey = lotId == null ? NIL : lotId;
        BigDecimal after;
        if (qtyBase.signum() > 0) {
            after = jdbc.queryForObject("""
                    insert into inv.stock_balance(factory_id, warehouse_id, bin_key, item_id, lot_key, inventory_class, bin_id, lot_id, qty_on_hand, updated_at)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    on conflict (warehouse_id, bin_key, item_id, lot_key, inventory_class)
                    do update set qty_on_hand = inv.stock_balance.qty_on_hand + excluded.qty_on_hand, updated_at = excluded.updated_at
                    returning qty_on_hand""", BigDecimal.class,
                    c.factoryId(), c.warehouseId(), binKey, c.itemId(), lotKey, c.inventoryClass().name(), c.binId(), lotId, qtyBase, now);
        } else {
            List<BigDecimal> updated = jdbc.queryForList("""
                    update inv.stock_balance set qty_on_hand = qty_on_hand + ?, updated_at = ?
                     where warehouse_id = ? and bin_key = ? and item_id = ? and lot_key = ? and inventory_class = ? and (qty_on_hand - qty_reserved) + ? >= 0
                    returning qty_on_hand""", BigDecimal.class,
                    qtyBase, now, c.warehouseId(), binKey, c.itemId(), lotKey, c.inventoryClass().name(), qtyBase);
            if (updated.isEmpty()) {
                throw new BusinessRuleException("INSUFFICIENT_STOCK",
                        "Insufficient stock for " + item.code() + " in this location (exceeds available quantity)",
                        Map.of("itemCode", item.code()));
            }
            after = updated.get(0);
        }
        return new PostingResult(ledgerId, false, qtyBase, after, lotId);
    }

    private ItemInfo checkBasics(PostingCommand c) {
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
        return items.find(c.itemId()).orElseThrow(() -> new BusinessRuleException("Item not found"));
    }

    private List<String> checkContent(PostingCommand c, ItemInfo item, BigDecimal qtyBase, boolean reversal) {
        if (!reversal && !items.isActiveInFactory(c.itemId(), c.factoryId())) {
            throw new BusinessRuleException("The item is not active in this factory");
        }
        if (qtyBase.signum() == 0) {
            throw new BusinessRuleException("The quantity is too small to record in " + item.baseUom());
        }
        List<String> serials = validateSerials(item, c, qtyBase);
        validateLotUsage(item, c);
        return serials;
    }

    /** Read-only twin of resolveLot: the lot must exist (or be creatable with valid dates) without creating it. */
    private void checkLotExists(ItemInfo item, PostingCommand c, boolean receiving, boolean reversal) {
        LotSpec spec = c.lot();
        if (!item.lotTracked() || spec == null) {
            return;
        }
        UUID existingLotId = null;
        if (spec.lotId() != null) {
            List<UUID> found = jdbc.queryForList("select id from inv.lot where id = ? and item_id = ?", UUID.class, spec.lotId(), item.id());
            if (found.isEmpty()) {
                throw new BusinessRuleException("The lot does not belong to this item");
            }
            existingLotId = found.get(0);
        } else {
            String lotNo = spec.lotNo().trim();
            List<UUID> found = jdbc.queryForList("select id from inv.lot where item_id = ? and lot_no = ?", UUID.class, item.id(), lotNo);
            if (!found.isEmpty()) {
                existingLotId = found.get(0);
            } else if (!receiving) {
                throw new BusinessRuleException("Lot " + lotNo + " does not exist for " + item.code());
            } else if (c.kind() != MovementKind.OUTPUT && item.shelfLifeDays() != null && spec.expiresAt() == null && spec.manufacturedAt() == null) {
                throw new BusinessRuleException(item.code() + " has a shelf life: give the expiry date or the manufacturing date of the new lot");
            }
        }
        if (existingLotId != null && !receiving && !reversal && OPERATIONAL_OUT_KINDS.contains(c.kind())) {
            checkLotUsableForIssue(c, existingLotId, clock.instant(), false);
        }
    }

    // ------------------------------------------------------------ tracking rules
    private void validateLotUsage(ItemInfo item, PostingCommand c) {
        boolean hasLot = c.lot() != null && (c.lot().lotId() != null || (c.lot().lotNo() != null && !c.lot().lotNo().isBlank()));
        if (item.lotTracked() && !hasLot) {
            throw new BusinessRuleException(item.code() + " is lot tracked: a lot is required");
        }
        if (!item.lotTracked() && hasLot) {
            throw new BusinessRuleException(item.code() + " is not lot tracked: remove the lot");
        }
        if (c.lot() != null) {
            normalizeInitialLotStatus(c.lot().initialStatus());
        }
    }

    /** Returns the cleaned serial list (empty for non-serial items) after checking count, uniqueness, whole quantity and serial policy. */
    private List<String> validateSerials(ItemInfo item, PostingCommand c, BigDecimal qtyBase) {
        List<String> supplied = c.serials() == null ? List.of() : c.serials().stream().map(s -> s == null ? "" : s.trim()).toList();
        if (!item.serialTracked()) {
            if (!supplied.isEmpty()) {
                throw new BusinessRuleException(item.code() + " is not serial tracked: remove the serial numbers");
            }
            return List.of();
        }
        if (c.kind() == MovementKind.OUTPUT) {
            String assignAt = serialAssignAt(item);
            if (!"OUTPUT".equals(assignAt)) {
                if (!supplied.isEmpty()) {
                    throw new BusinessRuleException("SERIAL_POLICY_VIOLATION",
                            item.code() + ": serials are assigned at " + assignAt + ", not at OUTPUT",
                            Map.of("itemCode", item.code(), "assignAt", assignAt));
                }
                return List.of();
            }
        }
        if (qtyBase.stripTrailingZeros().scale() > 0) {
            throw new BusinessRuleException("A serial tracked item can only move in whole units");
        }
        if (supplied.stream().anyMatch(String::isEmpty)) {
            throw new BusinessRuleException("Serial numbers must not be blank");
        }
        if (new HashSet<>(supplied).size() != supplied.size()) {
            throw new BusinessRuleException("Serial numbers must be unique within one posting");
        }
        if (qtyBase.abs().compareTo(BigDecimal.valueOf(supplied.size())) != 0) {
            throw new BusinessRuleException("Quantity " + qtyBase.abs().stripTrailingZeros().toPlainString() + " does not match " + supplied.size() + " serial number(s)");
        }
        return supplied;
    }

    static String serialAssignAt(ItemInfo item) {
        if (item.serialPolicy() == null) {
            return "OUTPUT";
        }
        Object raw = item.serialPolicy().get("assignAt");
        if (raw == null) {
            raw = item.serialPolicy().get("assign_at");
        }
        if (raw == null || raw.toString().isBlank()) {
            return "OUTPUT";
        }
        return raw.toString().trim().toUpperCase(Locale.ROOT);
    }

    private UUID resolveLot(ItemInfo item, PostingCommand c, boolean receiving, boolean reversal, OffsetDateTime now) {
        LotSpec spec = c.lot();
        String initialStatus = normalizeInitialLotStatus(spec.initialStatus());
        UUID lotId = null;
        if (spec.lotId() != null) {
            List<UUID> found = jdbc.queryForList("select id from inv.lot where id = ? and item_id = ?", UUID.class, spec.lotId(), item.id());
            if (found.isEmpty()) {
                throw new BusinessRuleException("The lot does not belong to this item");
            }
            lotId = found.get(0);
            if (receiving && "QUARANTINE".equals(initialStatus)) {
                jdbc.update("update inv.lot set status = 'QUARANTINE', updated_at = now() where id = ? and status = 'AVAILABLE'", lotId);
            }
        } else {
            String lotNo = spec.lotNo().trim();
            List<UUID> existing = jdbc.queryForList("select id from inv.lot where item_id = ? and lot_no = ?", UUID.class, item.id(), lotNo);
            if (!existing.isEmpty()) {
                lotId = existing.get(0);
                if (receiving && "QUARANTINE".equals(initialStatus)) {
                    jdbc.update("update inv.lot set status = 'QUARANTINE', updated_at = now() where id = ? and status = 'AVAILABLE'", lotId);
                }
            } else {
                if (!receiving) {
                    throw new BusinessRuleException("Lot " + lotNo + " does not exist for " + item.code());
                }
                Instant mfg = spec.manufacturedAt();
                Instant expires = spec.expiresAt();
                String origin = c.kind() == MovementKind.OUTPUT ? "PRODUCTION" : "RECEIPT";
                if (c.kind() == MovementKind.OUTPUT && mfg == null && expires == null) {
                    mfg = now.toInstant();
                }
                if (item.shelfLifeDays() != null && expires == null) {
                    if (mfg == null) {
                        throw new BusinessRuleException(item.code() + " has a shelf life: give the expiry date or the manufacturing date of the new lot");
                    }
                    expires = mfg.plus(Duration.ofDays(item.shelfLifeDays()));
                }
                jdbc.update("""
                        insert into inv.lot(id, item_id, lot_no, manufactured_at, expires_at, origin, status, source_doc_type, source_doc_id)
                        values (?, ?, ?, ?, ?, ?, ?, ?, ?) on conflict (item_id, lot_no) do nothing""",
                        UUID.randomUUID(), item.id(), lotNo, mfg == null ? null : Timestamp.from(mfg),
                        expires == null ? null : Timestamp.from(expires), origin, initialStatus, c.sourceDocType(), c.sourceDocId());
                lotId = jdbc.queryForObject("select id from inv.lot where item_id = ? and lot_no = ?", UUID.class, item.id(), lotNo);
            }
        }
        if (!receiving && !reversal && OPERATIONAL_OUT_KINDS.contains(c.kind())) {
            checkLotUsableForIssue(c, lotId, now.toInstant(), true);
        }
        return lotId;
    }

    private static String normalizeInitialLotStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return "AVAILABLE";
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        if (!"AVAILABLE".equals(normalized) && !"QUARANTINE".equals(normalized)) {
            throw new BusinessRuleException("Initial lot status must be AVAILABLE or QUARANTINE");
        }
        return normalized;
    }

    private void checkLotUsableForIssue(PostingCommand c, UUID lotId, Instant now, boolean recordAudit) {
        Map<String, Object> lot = jdbc.queryForMap("select lot_no, status, expires_at from inv.lot where id = ?", lotId);
        String lotNo = (String) lot.get("lot_no");
        String status = (String) lot.get("status");
        Timestamp expTs = (Timestamp) lot.get("expires_at");
        Instant expiresAt = expTs == null ? null : expTs.toInstant();

        if ("QUARANTINE".equals(status)) {
            throw new BusinessRuleException("LOT_QUARANTINED",
                    "Lot " + lotNo + " is quarantined and cannot be issued",
                    Map.of("lotId", lotId, "lotNo", lotNo));
        }
        if ("REJECTED".equals(status)) {
            throw new BusinessRuleException("LOT_REJECTED",
                    "Lot " + lotNo + " is rejected and cannot be issued",
                    Map.of("lotId", lotId, "lotNo", lotNo));
        }
        boolean expired = "EXPIRED".equals(status) || (expiresAt != null && !expiresAt.isAfter(now));
        if (expired) {
            String reason = c.expiredOverrideReason();
            if (reason == null || reason.isBlank()) {
                throw new BusinessRuleException("LOT_EXPIRED",
                        "Lot " + lotNo + " is expired and cannot be issued",
                        Map.of("lotId", lotId, "lotNo", lotNo));
            }
            if (!scope.current().canWarehouse("INV_EXPIRED_OVERRIDE", c.factoryId(), c.warehouseId())) {
                throw new AccessDeniedException("Missing INV_EXPIRED_OVERRIDE for this location");
            }
            if (recordAudit) {
                audit.record("LOT_EXPIRED_OVERRIDE", "lot", lotId, c.factoryId(), null,
                        Map.of("lotNo", lotNo, "reason", reason.trim(), "sourceDocType", c.sourceDocType(), "sourceDocId", c.sourceDocId()));
            }
        }
    }

    private void applySerials(ItemInfo item, PostingCommand c, UUID lotId, List<String> serials, boolean receiving, UUID ledgerId) {
        List<UUID> touched = new ArrayList<>();
        for (String serial : serials) {
            List<Map<String, Object>> rows = jdbc.queryForList("select id, status, warehouse_id, bin_id, lot_id, inventory_class from inv.serial_unit where item_id = ? and serial_no = ? for update",
                    item.id(), serial);
            if (receiving) {
                if (rows.isEmpty()) {
                    UUID id = UUID.randomUUID();
                    jdbc.update("""
                            insert into inv.serial_unit(id, item_id, serial_no, lot_id, status, factory_id, warehouse_id, bin_id, source_doc_type, source_doc_id, inventory_class)
                            values (?, ?, ?, ?, 'IN_STOCK', ?, ?, ?, ?, ?, ?)""", id, item.id(), serial, lotId, c.factoryId(), c.warehouseId(), c.binId(), c.sourceDocType(), c.sourceDocId(),
                            c.inventoryClass().name());
                    touched.add(id);
                } else if ("ADJUSTED_OUT".equals(rows.get(0).get("status"))) {
                    UUID id = (UUID) rows.get(0).get("id");
                    jdbc.update("update inv.serial_unit set status = 'IN_STOCK', lot_id = ?, factory_id = ?, warehouse_id = ?, bin_id = ?, inventory_class = ?, updated_at = now() where id = ?",
                            lotId, c.factoryId(), c.warehouseId(), c.binId(), c.inventoryClass().name(), id);
                    touched.add(id);
                } else {
                    throw new BusinessRuleException("Serial number " + serial + " already exists for " + item.code());
                }
            } else {
                Map<String, Object> row = rows.isEmpty() ? null : rows.get(0);
                boolean here = row != null && "IN_STOCK".equals(row.get("status")) && c.warehouseId().equals(row.get("warehouse_id"))
                        && java.util.Objects.equals(c.binId(), row.get("bin_id")) && java.util.Objects.equals(lotId, row.get("lot_id"))
                        && c.inventoryClass().name().equals(row.get("inventory_class"));
                if (!here) {
                    throw new BusinessRuleException("Serial number " + serial + " is not in stock at this location");
                }
                UUID id = (UUID) row.get("id");
                jdbc.update("update inv.serial_unit set status = 'ADJUSTED_OUT', warehouse_id = null, bin_id = null, updated_at = now() where id = ?", id);
                touched.add(id);
            }
        }
        for (UUID id : touched) {
            jdbc.update("insert into inv.stock_ledger_serial(ledger_id, serial_unit_id) values (?, ?)", ledgerId, id);
        }
    }

    /** Ledger rows already holding this command's idempotency key or its command id (at most two). */
    private List<Map<String, Object>> findExisting(PostingCommand c) {
        return jdbc.queryForList("""
                select id, item_id, warehouse_id, bin_id, lot_id, inventory_class, movement_kind, qty_delta_base, command_id,
                       source_doc_type, source_doc_id, source_line_id
                  from inv.stock_ledger
                 where (source_doc_type = ? and source_doc_id = ? and source_line_id = ? and movement_kind = ?)
                    or (?::uuid is not null and command_id = ?::uuid)
                 limit 2""", c.sourceDocType(), c.sourceDocId(), c.sourceLineId(), c.kind().name(), c.commandId(), c.commandId());
    }

    /** The retry must be the same posting: a different payload under the same key (or a reused command id) is a conflict, never a silent no-op. */
    private PostingResult duplicateOf(PostingCommand c, List<Map<String, Object>> rows, BigDecimal qtyBase) {
        if (rows.isEmpty()) {
            throw new IllegalStateException("Conflicting ledger entry vanished");
        }
        Map<String, Object> row = rows.get(0);
        boolean sameKey = c.sourceDocType().equals(row.get("source_doc_type")) && c.sourceDocId().equals(row.get("source_doc_id"))
                && c.sourceLineId().equals(row.get("source_line_id")) && c.kind().name().equals(row.get("movement_kind"));
        boolean samePayload = rows.size() == 1 && sameKey
                && c.itemId().equals(row.get("item_id")) && c.warehouseId().equals(row.get("warehouse_id"))
                && java.util.Objects.equals(c.binId(), row.get("bin_id")) && c.inventoryClass().name().equals(row.get("inventory_class"))
                && qtyBase.compareTo((BigDecimal) row.get("qty_delta_base")) == 0 && sameLot(c, (UUID) row.get("lot_id"));
        if (!samePayload) {
            throw new ConflictException("IDEMPOTENCY_KEY_REUSED", "This source line was already posted with different details (or the command id was reused)");
        }
        UUID lotId = (UUID) row.get("lot_id");
        List<BigDecimal> current = jdbc.queryForList("""
                select qty_on_hand from inv.stock_balance
                 where warehouse_id = ? and bin_key = ? and item_id = ? and lot_key = ? and inventory_class = ?""", BigDecimal.class,
                c.warehouseId(), c.binId() == null ? NIL : c.binId(), c.itemId(), lotId == null ? NIL : lotId, c.inventoryClass().name());
        return new PostingResult((UUID) row.get("id"), true, (BigDecimal) row.get("qty_delta_base"), current.isEmpty() ? BigDecimal.ZERO : current.get(0), lotId);
    }

    private boolean sameLot(PostingCommand c, UUID postedLotId) {
        LotSpec spec = c.lot();
        if (spec == null || (spec.lotId() == null && (spec.lotNo() == null || spec.lotNo().isBlank()))) {
            return postedLotId == null;
        }
        if (postedLotId == null) {
            return false;
        }
        if (spec.lotId() != null) {
            return spec.lotId().equals(postedLotId);
        }
        return jdbc.queryForList("select 1 from inv.lot where id = ? and lot_no = ?", postedLotId, spec.lotNo().trim()).size() == 1;
    }

    private static UUID currentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getPrincipal() instanceof AuditablePrincipal p ? p.auditId() : null;
    }
}
