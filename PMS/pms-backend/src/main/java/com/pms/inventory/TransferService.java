package com.pms.inventory;

import com.pms.item.ItemInfo;
import com.pms.item.ItemQuery;
import com.pms.platform.audit.AuditService;
import com.pms.platform.audit.AuditablePrincipal;
import com.pms.platform.idempotency.Idempotency;
import com.pms.platform.numbering.NumberingService;
import com.pms.platform.scope.FactoryDirectory;
import com.pms.platform.scope.LocationDirectory;
import com.pms.platform.scope.ScopeCatalog;
import com.pms.platform.scope.ScopeContext;
import com.pms.platform.scope.ScopeGuard;
import com.pms.platform.web.BusinessRuleException;
import com.pms.platform.web.ConflictException;
import com.pms.platform.web.NotFoundException;
import java.math.BigDecimal;
import java.sql.Array;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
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
import org.springframework.transaction.annotation.Transactional;

/**
 * Internal bin/warehouse transfers within one factory (A1 idempotency on POST, zero pricing fields per A5).
 */
@Service
@Transactional
class TransferService {

    private static final String VIEW = "INV_VIEW";
    private static final String MANAGE = "INV_TRANSFER";
    private static final UUID NIL = InventoryPostingService.NIL;

    private final JdbcTemplate jdbc;
    private final InventoryPostingService posting;
    private final ItemQuery items;
    private final ScopeCatalog catalog;
    private final LocationDirectory locations;
    private final FactoryDirectory factories;
    private final NumberingService numbering;
    private final ScopeGuard scope;
    private final AuditService audit;
    private final Clock clock;

    TransferService(JdbcTemplate jdbc, InventoryPostingService posting, ItemQuery items,
                    ScopeCatalog catalog, LocationDirectory locations, FactoryDirectory factories,
                    NumberingService numbering, ScopeGuard scope, AuditService audit, Clock clock) {
        this.jdbc = jdbc;
        this.posting = posting;
        this.items = items;
        this.catalog = catalog;
        this.locations = locations;
        this.factories = factories;
        this.numbering = numbering;
        this.scope = scope;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    List<TransferSummary> list(String status, UUID warehouseId, int limit) {
        ScopeContext ctx = scope.current();
        Set<UUID> visibleFactories = ctx.factoryIds(VIEW);
        Set<UUID> visibleWarehouses = ctx.warehouseIds(VIEW);
        if (visibleFactories.isEmpty() && visibleWarehouses.isEmpty()) {
            return List.of();
        }
        String normStatus = status == null || status.isBlank() ? null : status.trim().toUpperCase(Locale.ROOT);
        int clamped = Math.max(1, Math.min(limit, 500));
        List<TransferSummary> all = jdbc.query("""
                select t.id, t.no, t.factory_id, t.from_warehouse_id, t.to_warehouse_id,
                       t.status, t.reason, t.posted_by, t.posted_at, t.created_at,
                       (select count(*) from inv.transfer_line l where l.transfer_id = t.id) as line_count
                  from inv.transfer t
                 where (? is null or t.status = ?)
                   and (?::uuid is null or t.from_warehouse_id = ?::uuid or t.to_warehouse_id = ?::uuid)
                 order by t.created_at desc
                 limit ?""",
                (rs, n) -> new TransferSummary(
                        rs.getObject("id", UUID.class),
                        rs.getString("no"),
                        rs.getObject("factory_id", UUID.class),
                        rs.getObject("from_warehouse_id", UUID.class),
                        rs.getObject("to_warehouse_id", UUID.class),
                        rs.getString("status"),
                        rs.getString("reason"),
                        rs.getObject("posted_by", UUID.class),
                        instant(rs.getTimestamp("posted_at")),
                        instant(rs.getTimestamp("created_at")),
                        rs.getInt("line_count")),
                normStatus, normStatus, warehouseId, warehouseId, warehouseId, clamped);

        return all.stream()
                .filter(t -> ctx.canWarehouse(VIEW, t.factoryId(), t.fromWarehouseId())
                        || ctx.canWarehouse(VIEW, t.factoryId(), t.toWarehouseId()))
                .toList();
    }

    @Transactional(readOnly = true)
    TransferResponse get(UUID id) {
        TransferResponse t = loadResponse(id);
        requireVisible(t.factoryId(), t.fromWarehouseId(), t.toWarehouseId(), VIEW);
        return t;
    }

    TransferResponse create(TransferRequest req, UUID commandId) {
        UUID fromFactory = catalog.factoryOfWarehouse(req.fromWarehouseId())
                .orElseThrow(() -> new NotFoundException("Source warehouse not found"));
        UUID toFactory = catalog.factoryOfWarehouse(req.toWarehouseId())
                .orElseThrow(() -> new NotFoundException("Destination warehouse not found"));
        TransferValidation.requireSameFactory(fromFactory, toFactory);
        requireBothWarehouses(fromFactory, req.fromWarehouseId(), req.toWarehouseId());

        if (commandId != null) {
            Idempotency.lock(jdbc, "transfer-create", commandId);
            List<UUID> existing = jdbc.queryForList(
                    "select id from inv.transfer where command_id = ?", UUID.class, commandId);
            if (!existing.isEmpty()) {
                TransferResponse prev = loadResponse(existing.get(0));
                if (!req.fromWarehouseId().equals(prev.fromWarehouseId())
                        || !req.toWarehouseId().equals(prev.toWarehouseId())
                        || req.lines().size() != prev.lines().size()) {
                    throw new ConflictException("IDEMPOTENCY_KEY_REUSED",
                            "This Idempotency-Key was already used for a different transfer");
                }
                return prev.asDuplicate();
            }
        }

        FactoryDirectory.FactoryRef ref = factories.find(fromFactory)
                .orElseThrow(() -> new NotFoundException("Factory not found"));
        String no = numbering.next(ref.id(), ref.code(), "TRF", ZoneId.of(ref.timezone()));
        UUID id = UUID.randomUUID();
        UUID me = currentStaff();
        Instant now = clock.instant();

        jdbc.update("""
                insert into inv.transfer(
                    id, created_at, updated_at, created_by, updated_by, version,
                    no, factory_id, from_warehouse_id, to_warehouse_id, status, reason, command_id)
                values (?, ?, ?, ?, ?, 0, ?, ?, ?, ?, 'DRAFT', ?, ?)""",
                id, Timestamp.from(now), Timestamp.from(now), me, me,
                no, fromFactory, req.fromWarehouseId(), req.toWarehouseId(),
                blankToNull(req.reason()), commandId);

        int lineNo = 1;
        for (TransferLineRequest ln : req.lines()) {
            TransferValidation.requireDifferentLocation(
                    req.fromWarehouseId(), req.toWarehouseId(), ln.fromBinId(), ln.toBinId(), lineNo);
            TransferValidation.requirePositiveQty(ln.qty(), lineNo);
            if (ln.fromBinId() != null && !locations.warehouseOfBin(ln.fromBinId()).map(req.fromWarehouseId()::equals).orElse(false)) {
                throw new BusinessRuleException("Line " + lineNo + ": source bin does not belong to source warehouse");
            }
            if (ln.toBinId() != null && !locations.warehouseOfBin(ln.toBinId()).map(req.toWarehouseId()::equals).orElse(false)) {
                throw new BusinessRuleException("Line " + lineNo + ": destination bin does not belong to destination warehouse");
            }
            items.find(ln.itemId()).orElseThrow(() -> new NotFoundException("Item not found: " + ln.itemId()));
            UUID lotId = resolveLotId(ln.itemId(), ln.lotId(), ln.lotNo(), lineNo);
            String lotNo = blankToNull(ln.lotNo());
            if (lotNo == null && lotId != null) {
                lotNo = jdbc.queryForObject("select lot_no from inv.lot where id = ?", String.class, lotId);
            }
            String[] serialArr = ln.serials() == null || ln.serials().isEmpty()
                    ? null
                    : ln.serials().stream().map(String::trim).toArray(String[]::new);

            jdbc.update("""
                    insert into inv.transfer_line(
                        id, transfer_id, line_no, item_id, from_bin_id, to_bin_id,
                        lot_id, lot_no, inventory_class, qty, uom, serials)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                    UUID.randomUUID(), id, lineNo, ln.itemId(), ln.fromBinId(), ln.toBinId(),
                    lotId, lotNo, ln.inventoryClass().name(), ln.qty(), ln.uom().trim().toUpperCase(Locale.ROOT), serialArr);
            lineNo++;
        }

        TransferResponse created = loadResponse(id);
        audit.record("TRANSFER_CREATED", "transfer", id, fromFactory, null, created);
        return created;
    }

    TransferResponse post(UUID id, UUID commandId) {
        Idempotency.lock(jdbc, "transfer-post", commandId);
        List<Map<String, Object>> conflictOther = jdbc.queryForList(
                "select id from inv.transfer where post_command_id = ? and id <> ?", commandId, id);
        if (!conflictOther.isEmpty()) {
            throw new ConflictException("IDEMPOTENCY_KEY_REUSED",
                    "This Idempotency-Key was already used for another transfer");
        }

        Map<String, Object> head = lockHeader(id);
        UUID factoryId = (UUID) head.get("factory_id");
        UUID fromWh = (UUID) head.get("from_warehouse_id");
        UUID toWh = (UUID) head.get("to_warehouse_id");
        requireBothWarehouses(factoryId, fromWh, toWh);

        String status = (String) head.get("status");
        UUID existingCmd = (UUID) head.get("post_command_id");
        if ("POSTED".equals(status) && commandId.equals(existingCmd)) {
            UUID postedBy = (UUID) head.get("posted_by");
            if (!currentStaff().equals(postedBy)) {
                throw new ConflictException("IDEMPOTENCY_KEY_REUSED",
                        "This Idempotency-Key was already used by another user");
            }
            return loadResponse(id).asDuplicate();
        }
        TransferValidation.requireStatus(status, Set.of("DRAFT"), "post");

        Idempotency.lock(jdbc, "transfer-factory", factoryId);
        List<TransferLineResponse> lines = new ArrayList<>(loadLines(id));
        lines.sort(Comparator.comparing(TransferLineResponse::itemId)
                .thenComparing(l -> l.lotId() == null ? NIL : l.lotId())
                .thenComparingInt(TransferLineResponse::lineNo));

        for (TransferLineResponse l : lines) {
            LotSpec lot = l.lotId() != null
                    ? new LotSpec(null, l.lotId(), null, null)
                    : (l.lotNo() != null ? new LotSpec(l.lotNo(), null, null, null) : null);
            List<String> serials = l.serials().isEmpty() ? null : l.serials();
            InventoryClass cls = InventoryClass.valueOf(l.inventoryClass());
            try {
                posting.post(new PostingCommand(
                        factoryId, fromWh, l.fromBinId(), l.itemId(), cls,
                        MovementKind.TRANSFER_OUT, l.qty().negate(), l.uom(), lot, serials,
                        "TRANSFER", id, l.lineNo() + "-out", null, id));
                posting.post(new PostingCommand(
                        factoryId, toWh, l.toBinId(), l.itemId(), cls,
                        MovementKind.TRANSFER_IN, l.qty(), l.uom(), lot, serials,
                        "TRANSFER", id, l.lineNo() + "-in", null, id));
            } catch (BusinessRuleException e) {
                throw new BusinessRuleException(e.code(), "Line " + l.lineNo() + ": " + e.getMessage(), e.details());
            }
        }

        UUID me = currentStaff();
        Instant now = clock.instant();
        jdbc.update("""
                update inv.transfer
                   set status = 'POSTED',
                       post_command_id = ?,
                       posted_by = ?,
                       posted_at = ?,
                       updated_by = ?,
                       updated_at = ?,
                       version = version + 1
                 where id = ?""",
                commandId, me, Timestamp.from(now), me, Timestamp.from(now), id);

        TransferResponse res = loadResponse(id);
        audit.record("TRANSFER_POSTED", "transfer", id, factoryId, null, res);
        return res;
    }

    TransferResponse cancel(UUID id) {
        Map<String, Object> head = lockHeader(id);
        UUID factoryId = (UUID) head.get("factory_id");
        requireBothWarehouses(factoryId, (UUID) head.get("from_warehouse_id"), (UUID) head.get("to_warehouse_id"));
        TransferValidation.requireStatus((String) head.get("status"), Set.of("DRAFT"), "cancel");
        Instant now = clock.instant();
        jdbc.update("""
                update inv.transfer
                   set status = 'CANCELLED', updated_by = ?, updated_at = ?, version = version + 1
                 where id = ?""", currentStaff(), Timestamp.from(now), id);
        TransferResponse res = loadResponse(id);
        audit.record("TRANSFER_CANCELLED", "transfer", id, factoryId, null, res);
        return res;
    }

    private UUID resolveLotId(UUID itemId, UUID lotId, String lotNo, int lineNo) {
        if (lotId != null) {
            return lotId;
        }
        String norm = blankToNull(lotNo);
        if (norm == null) {
            return null;
        }
        List<UUID> found = jdbc.queryForList(
                "select id from inv.lot where item_id = ? and lot_no = ?", UUID.class, itemId, norm);
        if (found.isEmpty()) {
            throw new BusinessRuleException("Line " + lineNo + ": lot " + norm + " does not exist");
        }
        return found.get(0);
    }

    private Map<String, Object> lockHeader(UUID id) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                select id, no, factory_id, from_warehouse_id, to_warehouse_id, status,
                       reason, post_command_id, posted_by, posted_at, created_at, version
                  from inv.transfer where id = ? for update""", id);
        if (rows.isEmpty()) {
            throw new NotFoundException("Transfer not found: " + id);
        }
        return rows.get(0);
    }

    private TransferResponse loadResponse(UUID id) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                select id, no, factory_id, from_warehouse_id, to_warehouse_id, status,
                       reason, posted_by, posted_at, created_at, version
                  from inv.transfer where id = ?""", id);
        if (rows.isEmpty()) {
            throw new NotFoundException("Transfer not found: " + id);
        }
        Map<String, Object> h = rows.get(0);
        return new TransferResponse(
                (UUID) h.get("id"),
                (String) h.get("no"),
                (UUID) h.get("factory_id"),
                (UUID) h.get("from_warehouse_id"),
                (UUID) h.get("to_warehouse_id"),
                (String) h.get("status"),
                (String) h.get("reason"),
                (UUID) h.get("posted_by"),
                instant((Timestamp) h.get("posted_at")),
                instant((Timestamp) h.get("created_at")),
                ((Number) h.get("version")).longValue(),
                loadLines(id),
                false);
    }

    private List<TransferLineResponse> loadLines(UUID transferId) {
        return jdbc.query("""
                select l.line_no, l.item_id, l.from_bin_id, l.to_bin_id, l.lot_id, l.lot_no,
                       l.inventory_class, l.qty, l.uom, l.serials
                  from inv.transfer_line l
                 where l.transfer_id = ?
                 order by l.line_no""",
                (rs, n) -> {
                    Array arr = rs.getArray("serials");
                    List<String> serials = arr == null ? List.of() : Arrays.asList((String[]) arr.getArray());
                    UUID itemId = rs.getObject("item_id", UUID.class);
                    String code = items.find(itemId).map(ItemInfo::code).orElse(itemId.toString());
                    return new TransferLineResponse(
                            rs.getInt("line_no"),
                            itemId,
                            code,
                            rs.getObject("from_bin_id", UUID.class),
                            rs.getObject("to_bin_id", UUID.class),
                            rs.getObject("lot_id", UUID.class),
                            rs.getString("lot_no"),
                            rs.getString("inventory_class"),
                            rs.getBigDecimal("qty"),
                            rs.getString("uom"),
                            serials);
                },
                transferId);
    }

    private void requireVisible(UUID factoryId, UUID fromWh, UUID toWh, String perm) {
        if (!scope.current().canWarehouse(perm, factoryId, fromWh)
                && !scope.current().canWarehouse(perm, factoryId, toWh)) {
            throw new AccessDeniedException("Missing " + perm + " for transfer warehouses");
        }
    }

    private void requireBothWarehouses(UUID factoryId, UUID fromWh, UUID toWh) {
        if (!scope.current().canWarehouse(MANAGE, factoryId, fromWh)
                || !scope.current().canWarehouse(MANAGE, factoryId, toWh)) {
            throw new AccessDeniedException("Missing " + MANAGE + " for both source and destination warehouses");
        }
    }

    private static UUID currentStaff() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof AuditablePrincipal p) {
            return p.auditId();
        }
        throw new AccessDeniedException("Not signed in");
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static Instant instant(Timestamp ts) {
        return ts == null ? null : ts.toInstant();
    }
}
