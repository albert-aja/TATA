package com.pms.inventory;

import com.pms.approval.ApprovalService;
import com.pms.approval.ApprovalSubmitCommand;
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
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Physical stock counts: OPEN -> SUBMITTED -> (four-eyes approve & POSTED via InventoryPostingService | REJECTED).
 * Zero financial valuation/tax fields per A5.
 */
@Service
@Transactional
class StockCountService {

    private static final String VIEW = "INV_VIEW";
    private static final String MANAGE = "INV_COUNT";
    private static final String APPROVE = "INV_COUNT_APPROVE";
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
    private final ApprovalService approvals;
    private final Clock clock;

    StockCountService(JdbcTemplate jdbc, InventoryPostingService posting, ItemQuery items,
                      ScopeCatalog catalog, LocationDirectory locations, FactoryDirectory factories,
                      NumberingService numbering, ScopeGuard scope, AuditService audit,
                      ApprovalService approvals, Clock clock) {
        this.jdbc = jdbc;
        this.posting = posting;
        this.items = items;
        this.catalog = catalog;
        this.locations = locations;
        this.factories = factories;
        this.numbering = numbering;
        this.scope = scope;
        this.audit = audit;
        this.approvals = approvals;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    List<StockCountSummary> list(String status, UUID warehouseId, int limit) {
        ScopeContext ctx = scope.current();
        if (ctx.factoryIds(VIEW).isEmpty() && ctx.warehouseIds(VIEW).isEmpty()) {
            return List.of();
        }
        String normStatus = status == null || status.isBlank() ? null : status.trim().toUpperCase(Locale.ROOT);
        int clamped = Math.max(1, Math.min(limit, 500));
        List<StockCountSummary> all = jdbc.query("""
                select c.id, c.no, c.factory_id, c.warehouse_id, c.bin_id, c.count_type, c.status,
                       c.reason, c.submitted_by, c.approved_by, c.created_at,
                       (select count(*) from inv.stock_count_line l where l.stock_count_id = c.id) as line_count
                  from inv.stock_count c
                 where (? is null or c.status = ?)
                   and (?::uuid is null or c.warehouse_id = ?::uuid)
                 order by c.created_at desc
                 limit ?""",
                (rs, n) -> new StockCountSummary(
                        rs.getObject("id", UUID.class),
                        rs.getString("no"),
                        rs.getObject("factory_id", UUID.class),
                        rs.getObject("warehouse_id", UUID.class),
                        rs.getObject("bin_id", UUID.class),
                        rs.getString("count_type"),
                        rs.getString("status"),
                        rs.getString("reason"),
                        rs.getObject("submitted_by", UUID.class),
                        rs.getObject("approved_by", UUID.class),
                        instant(rs.getTimestamp("created_at")),
                        rs.getInt("line_count")),
                normStatus, normStatus, warehouseId, warehouseId, clamped);

        return all.stream()
                .filter(c -> ctx.canWarehouse(VIEW, c.factoryId(), c.warehouseId()))
                .toList();
    }

    @Transactional(readOnly = true)
    StockCountResponse get(UUID id) {
        StockCountResponse res = loadResponse(id);
        requireWarehouse(res.factoryId(), res.warehouseId(), VIEW);
        return res;
    }

    StockCountResponse create(CreateStockCountRequest req, UUID commandId) {
        UUID factoryId = catalog.factoryOfWarehouse(req.warehouseId())
                .orElseThrow(() -> new NotFoundException("Warehouse not found"));
        requireWarehouse(factoryId, req.warehouseId(), MANAGE);
        if (req.binId() != null && !locations.warehouseOfBin(req.binId()).map(req.warehouseId()::equals).orElse(false)) {
            throw new BusinessRuleException("Specified bin does not belong to the warehouse");
        }

        if (commandId != null) {
            Idempotency.lock(jdbc, "stock-count-create", commandId);
            List<UUID> existing = jdbc.queryForList(
                    "select id from inv.stock_count where command_id = ?", UUID.class, commandId);
            if (!existing.isEmpty()) {
                StockCountResponse prev = loadResponse(existing.get(0));
                if (!req.warehouseId().equals(prev.warehouseId()) || !Objects.equals(req.binId(), prev.binId())) {
                    throw new ConflictException("IDEMPOTENCY_KEY_REUSED",
                            "This Idempotency-Key was already used for a different stock count");
                }
                return prev.asDuplicate();
            }
        }

        String countType = req.countType() == null || req.countType().isBlank()
                ? "CYCLE"
                : req.countType().trim().toUpperCase(Locale.ROOT);
        if (!Set.of("CYCLE", "FULL", "SPOT").contains(countType)) {
            throw new BusinessRuleException("countType must be CYCLE, FULL, or SPOT");
        }

        FactoryDirectory.FactoryRef ref = factories.find(factoryId)
                .orElseThrow(() -> new NotFoundException("Factory not found"));
        String no = numbering.next(ref.id(), ref.code(), "CNT", ZoneId.of(ref.timezone()));
        UUID id = UUID.randomUUID();
        UUID me = currentStaff();
        Instant now = clock.instant();

        jdbc.update("""
                insert into inv.stock_count(
                    id, created_at, updated_at, created_by, updated_by, version,
                    no, factory_id, warehouse_id, bin_id, count_type, status, reason, command_id)
                values (?, ?, ?, ?, ?, 0, ?, ?, ?, ?, ?, 'OPEN', ?, ?)""",
                id, Timestamp.from(now), Timestamp.from(now), me, me,
                no, factoryId, req.warehouseId(), req.binId(), countType, blankToNull(req.reason()), commandId);

        int lineNo = 1;
        if (req.lines() == null || req.lines().isEmpty()) {
            List<Map<String, Object>> balances = jdbc.queryForList("""
                    select b.item_id, b.bin_id, b.lot_id, l.lot_no, b.inventory_class, b.qty_on_hand
                      from inv.stock_balance b
                      left join inv.lot l on l.id = b.lot_id
                     where b.warehouse_id = ?
                       and (?::uuid is null or b.bin_id = ?::uuid)
                       and b.qty_on_hand > 0
                     order by b.item_id, b.bin_key, b.lot_key, b.inventory_class""",
                    req.warehouseId(), req.binId(), req.binId());
            for (Map<String, Object> b : balances) {
                UUID itemId = (UUID) b.get("item_id");
                String uom = items.find(itemId).map(ItemInfo::baseUom).orElse("EA");
                jdbc.update("""
                        insert into inv.stock_count_line(
                            id, stock_count_id, line_no, item_id, bin_id, lot_id, lot_no,
                            inventory_class, system_qty, uom)
                        values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                        UUID.randomUUID(), id, lineNo++, itemId, b.get("bin_id"), b.get("lot_id"),
                        b.get("lot_no"), b.get("inventory_class"), b.get("qty_on_hand"), uom);
            }
        } else {
            for (CreateStockCountLineInput in : req.lines()) {
                ItemInfo item = items.find(in.itemId())
                        .orElseThrow(() -> new NotFoundException("Item not found: " + in.itemId()));
                BigDecimal sysQty = lookupSystemQty(req.warehouseId(), in.binId(), in.itemId(), in.lotId(), in.inventoryClass().name());
                String lotNo = in.lotId() == null ? null : lookupLotNo(in.lotId());
                jdbc.update("""
                        insert into inv.stock_count_line(
                            id, stock_count_id, line_no, item_id, bin_id, lot_id, lot_no,
                            inventory_class, system_qty, uom)
                        values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                        UUID.randomUUID(), id, lineNo++, in.itemId(), in.binId(), in.lotId(),
                        lotNo, in.inventoryClass().name(), sysQty, item.baseUom());
            }
        }

        StockCountResponse created = loadResponse(id);
        audit.record("STOCK_COUNT_CREATED", "stock_count", id, factoryId, null, created);
        return created;
    }

    StockCountResponse recordLines(UUID id, RecordCountLinesRequest req, UUID commandId) {
        if (commandId != null) {
            Idempotency.lock(jdbc, "stock-count-lines", commandId);
        }
        Map<String, Object> head = lockHeader(id);
        UUID factoryId = (UUID) head.get("factory_id");
        UUID warehouseId = (UUID) head.get("warehouse_id");
        requireWarehouse(factoryId, warehouseId, MANAGE);
        StockCountValidation.requireStatus((String) head.get("status"), Set.of("OPEN"), "record lines on");

        Integer maxLineNo = jdbc.queryForObject(
                "select coalesce(max(line_no), 0) from inv.stock_count_line where stock_count_id = ?",
                Integer.class, id);
        int nextLineNo = (maxLineNo == null ? 0 : maxLineNo) + 1;

        for (RecordCountLineInput ln : req.lines()) {
            StockCountValidation.requireNonNegativeCounted(ln.countedQty());
            if (ln.binId() != null && !locations.warehouseOfBin(ln.binId()).map(warehouseId::equals).orElse(false)) {
                throw new BusinessRuleException("Bin " + ln.binId() + " does not belong to warehouse");
            }
            String[] serialArr = ln.serialsCounted() == null || ln.serialsCounted().isEmpty()
                    ? null
                    : ln.serialsCounted().stream().map(String::trim).toArray(String[]::new);

            if (ln.lineNo() != null) {
                List<Map<String, Object>> existingLine = jdbc.queryForList("""
                        select id, system_qty from inv.stock_count_line
                         where stock_count_id = ? and line_no = ?""", id, ln.lineNo());
                if (existingLine.isEmpty()) {
                    throw new NotFoundException("Stock count line #" + ln.lineNo() + " not found");
                }
                BigDecimal sysQty = (BigDecimal) existingLine.get(0).get("system_qty");
                BigDecimal varQty = StockCountValidation.computeVariance(sysQty, ln.countedQty());
                jdbc.update("""
                        update inv.stock_count_line
                           set counted_qty = ?,
                               variance_qty = ?,
                               serials_counted = ?,
                               note = ?
                         where id = ?""",
                        ln.countedQty(), varQty, serialArr, blankToNull(ln.note()), existingLine.get(0).get("id"));
            } else {
                ItemInfo item = items.find(ln.itemId())
                        .orElseThrow(() -> new NotFoundException("Item not found: " + ln.itemId()));
                BigDecimal sysQty = lookupSystemQty(warehouseId, ln.binId(), ln.itemId(), ln.lotId(), ln.inventoryClass().name());
                BigDecimal varQty = StockCountValidation.computeVariance(sysQty, ln.countedQty());
                String lotNo = ln.lotId() == null ? null : lookupLotNo(ln.lotId());
                jdbc.update("""
                        insert into inv.stock_count_line(
                            id, stock_count_id, line_no, item_id, bin_id, lot_id, lot_no,
                            inventory_class, system_qty, counted_qty, variance_qty, uom, serials_counted, note)
                        values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                        UUID.randomUUID(), id, nextLineNo++, ln.itemId(), ln.binId(), ln.lotId(), lotNo,
                        ln.inventoryClass().name(), sysQty, ln.countedQty(), varQty, item.baseUom(),
                        serialArr, blankToNull(ln.note()));
            }
        }

        jdbc.update("update inv.stock_count set updated_by = ?, updated_at = ?, version = version + 1 where id = ?",
                currentStaff(), Timestamp.from(clock.instant()), id);
        return loadResponse(id);
    }

    StockCountResponse submit(UUID id) {
        Map<String, Object> head = lockHeader(id);
        UUID factoryId = (UUID) head.get("factory_id");
        UUID warehouseId = (UUID) head.get("warehouse_id");
        requireWarehouse(factoryId, warehouseId, MANAGE);
        StockCountValidation.requireStatus((String) head.get("status"), Set.of("OPEN"), "submit");

        Integer totalLines = jdbc.queryForObject(
                "select count(*) from inv.stock_count_line where stock_count_id = ?", Integer.class, id);
        Integer uncounted = jdbc.queryForObject(
                "select count(*) from inv.stock_count_line where stock_count_id = ? and counted_qty is null",
                Integer.class, id);
        StockCountValidation.requireAllLinesCounted(
                totalLines == null ? 0 : totalLines,
                uncounted == null ? 0 : uncounted);

        UUID me = currentStaff();
        Instant now = clock.instant();
        jdbc.update("""
                update inv.stock_count
                   set status = 'SUBMITTED', submitted_by = ?, updated_by = ?, updated_at = ?, version = version + 1
                 where id = ?""", me, me, Timestamp.from(now), id);

        StockCountResponse res = loadResponse(id);
        audit.record("STOCK_COUNT_SUBMITTED", "stock_count", id, factoryId, null, res);
        BigDecimal qtyAbs = res.lines().stream()
                .map(l -> l.varianceQty() == null ? BigDecimal.ZERO : l.varianceQty().abs())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        approvals.submit(new ApprovalSubmitCommand(
                "STOCK_COUNT", id, res.no(), factoryId, warehouseId, me,
                Map.of("qty_abs", qtyAbs, "line_count", res.lines().size()), null));
        return loadResponse(id);
    }

    StockCountResponse approve(UUID id, String note, UUID commandId) {
        Idempotency.lock(jdbc, "stock-count-approve", commandId);
        List<Map<String, Object>> conflictOther = jdbc.queryForList(
                "select id from inv.stock_count where post_command_id = ? and id <> ?", commandId, id);
        if (!conflictOther.isEmpty()) {
            throw new ConflictException("IDEMPOTENCY_KEY_REUSED",
                    "This Idempotency-Key was already used for another stock count");
        }

        Map<String, Object> head = lockHeader(id);
        UUID factoryId = (UUID) head.get("factory_id");
        UUID warehouseId = (UUID) head.get("warehouse_id");
        requireWarehouse(factoryId, warehouseId, APPROVE);

        String status = (String) head.get("status");
        UUID existingCmd = (UUID) head.get("post_command_id");
        if ("POSTED".equals(status) && commandId.equals(existingCmd)) {
            if (!currentStaff().equals(head.get("approved_by"))) {
                throw new ConflictException("IDEMPOTENCY_KEY_REUSED",
                        "This Idempotency-Key was already used by another approver");
            }
            return loadResponse(id).asDuplicate();
        }
        StockCountValidation.requireStatus(status, Set.of("SUBMITTED"), "approve");
        approvals.approveByDocument("STOCK_COUNT", id, note, "WEB", commandId);
        return loadResponse(id);
    }

    StockCountResponse reject(UUID id, String note) {
        Map<String, Object> head = lockHeader(id);
        UUID factoryId = (UUID) head.get("factory_id");
        requireWarehouse(factoryId, (UUID) head.get("warehouse_id"), APPROVE);
        StockCountValidation.requireStatus((String) head.get("status"), Set.of("SUBMITTED"), "reject");
        String reason = note == null || note.isBlank() ? "Rejected" : note.trim();
        approvals.rejectByDocument("STOCK_COUNT", id, reason, "WEB", null);
        return loadResponse(id);
    }

    StockCountResponse cancel(UUID id) {
        Map<String, Object> head = lockHeader(id);
        UUID factoryId = (UUID) head.get("factory_id");
        requireWarehouse(factoryId, (UUID) head.get("warehouse_id"), MANAGE);
        String status = (String) head.get("status");
        StockCountValidation.requireStatus(status, Set.of("OPEN", "SUBMITTED"), "cancel");
        if ("SUBMITTED".equals(status)) {
            approvals.cancelByDocumentIfPending("STOCK_COUNT", id, "Cancelled by creator");
        }
        completeCancellation(id, currentStaff());
        return loadResponse(id);
    }

    void completeApproval(UUID id, UUID decidedBy, String note, UUID commandId) {
        Map<String, Object> head = lockHeader(id);
        UUID factoryId = (UUID) head.get("factory_id");
        UUID warehouseId = (UUID) head.get("warehouse_id");
        StockCountValidation.requireStatus((String) head.get("status"), Set.of("SUBMITTED"), "approve");

        List<StockCountLineResponse> lines = new ArrayList<>(loadLines(id));
        lines.sort(Comparator.comparing(StockCountLineResponse::itemId)
                .thenComparing(l -> l.lotId() == null ? NIL : l.lotId())
                .thenComparingInt(StockCountLineResponse::lineNo));

        for (StockCountLineResponse l : lines) {
            if (l.varianceQty() == null || l.varianceQty().signum() == 0) {
                continue;
            }
            LotSpec lot = l.lotId() == null ? null : new LotSpec(null, l.lotId(), null, null);
            List<String> serials = l.serialsCounted().isEmpty() ? null : l.serialsCounted();
            try {
                posting.post(new PostingCommand(
                        factoryId, warehouseId, l.binId(), l.itemId(), InventoryClass.valueOf(l.inventoryClass()),
                        MovementKind.COUNT_ADJUST, l.varianceQty(), l.uom(), lot, serials,
                        "STOCK_COUNT", id, Integer.toString(l.lineNo()), null, id));
            } catch (BusinessRuleException e) {
                throw new BusinessRuleException(e.code(), "Line " + l.lineNo() + ": " + e.getMessage(), e.details());
            }
        }

        Instant now = clock.instant();
        jdbc.update("""
                update inv.stock_count
                   set status = 'POSTED',
                       post_command_id = ?,
                       approved_by = ?,
                       decided_at = ?,
                       decision_note = ?,
                       updated_by = ?,
                       updated_at = ?,
                       version = version + 1
                 where id = ?""",
                commandId, decidedBy, Timestamp.from(now), blankToNull(note), decidedBy, Timestamp.from(now), id);

        StockCountResponse res = loadResponse(id);
        audit.record("STOCK_COUNT_APPROVED", "stock_count", id, factoryId, null, res);
        audit.record("STOCK_COUNT_POSTED", "stock_count", id, factoryId, null, res);
    }

    void completeRejection(UUID id, UUID decidedBy, String reason) {
        Map<String, Object> head = lockHeader(id);
        UUID factoryId = (UUID) head.get("factory_id");
        StockCountValidation.requireStatus((String) head.get("status"), Set.of("SUBMITTED"), "reject");
        Instant now = clock.instant();
        jdbc.update("""
                update inv.stock_count
                   set status = 'REJECTED', approved_by = ?, decided_at = ?, decision_note = ?,
                       updated_by = ?, updated_at = ?, version = version + 1
                 where id = ?""",
                decidedBy, Timestamp.from(now), blankToNull(reason), decidedBy, Timestamp.from(now), id);
        StockCountResponse res = loadResponse(id);
        audit.record("STOCK_COUNT_REJECTED", "stock_count", id, factoryId, null, res);
    }

    void completeCancellation(UUID id, UUID actorId) {
        Map<String, Object> head = lockHeader(id);
        if ("CANCELLED".equals(head.get("status"))) {
            return;
        }
        UUID factoryId = (UUID) head.get("factory_id");
        StockCountValidation.requireStatus((String) head.get("status"), Set.of("OPEN", "SUBMITTED"), "cancel");
        jdbc.update("""
                update inv.stock_count
                   set status = 'CANCELLED', updated_by = ?, updated_at = ?, version = version + 1
                 where id = ?""", actorId, Timestamp.from(clock.instant()), id);
        StockCountResponse res = loadResponse(id);
        audit.record("STOCK_COUNT_CANCELLED", "stock_count", id, factoryId, null, res);
    }

    private BigDecimal lookupSystemQty(UUID warehouseId, UUID binId, UUID itemId, UUID lotId, String cls) {
        List<BigDecimal> rows = jdbc.queryForList("""
                select qty_on_hand from inv.stock_balance
                 where warehouse_id = ? and bin_key = ? and item_id = ? and lot_key = ? and inventory_class = ?""",
                BigDecimal.class, warehouseId, binId == null ? NIL : binId, itemId, lotId == null ? NIL : lotId, cls);
        return rows.isEmpty() ? BigDecimal.ZERO : rows.get(0);
    }

    private String lookupLotNo(UUID lotId) {
        List<String> rows = jdbc.queryForList("select lot_no from inv.lot where id = ?", String.class, lotId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private Map<String, Object> lockHeader(UUID id) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                select id, no, factory_id, warehouse_id, bin_id, count_type, status, reason,
                       post_command_id, submitted_by, approved_by, decided_at, decision_note, created_at, version
                  from inv.stock_count where id = ? for update""", id);
        if (rows.isEmpty()) {
            throw new NotFoundException("Stock count not found: " + id);
        }
        return rows.get(0);
    }

    private StockCountResponse loadResponse(UUID id) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                select id, no, factory_id, warehouse_id, bin_id, count_type, status, reason,
                       submitted_by, approved_by, decided_at, decision_note, created_at, version
                  from inv.stock_count where id = ?""", id);
        if (rows.isEmpty()) {
            throw new NotFoundException("Stock count not found: " + id);
        }
        Map<String, Object> h = rows.get(0);
        return new StockCountResponse(
                (UUID) h.get("id"),
                (String) h.get("no"),
                (UUID) h.get("factory_id"),
                (UUID) h.get("warehouse_id"),
                (UUID) h.get("bin_id"),
                (String) h.get("count_type"),
                (String) h.get("status"),
                (String) h.get("reason"),
                (UUID) h.get("submitted_by"),
                (UUID) h.get("approved_by"),
                instant((Timestamp) h.get("decided_at")),
                (String) h.get("decision_note"),
                instant((Timestamp) h.get("created_at")),
                ((Number) h.get("version")).longValue(),
                loadLines(id),
                false);
    }

    private List<StockCountLineResponse> loadLines(UUID countId) {
        return jdbc.query("""
                select line_no, item_id, bin_id, lot_id, lot_no, inventory_class,
                       system_qty, counted_qty, variance_qty, uom, serials_counted, note
                  from inv.stock_count_line
                 where stock_count_id = ?
                 order by line_no""",
                (rs, n) -> {
                    Array arr = rs.getArray("serials_counted");
                    List<String> serials = arr == null ? List.of() : Arrays.asList((String[]) arr.getArray());
                    UUID itemId = rs.getObject("item_id", UUID.class);
                    String code = items.find(itemId).map(ItemInfo::code).orElse(itemId.toString());
                    return new StockCountLineResponse(
                            rs.getInt("line_no"),
                            itemId,
                            code,
                            rs.getObject("bin_id", UUID.class),
                            rs.getObject("lot_id", UUID.class),
                            rs.getString("lot_no"),
                            rs.getString("inventory_class"),
                            rs.getBigDecimal("system_qty"),
                            rs.getBigDecimal("counted_qty"),
                            rs.getBigDecimal("variance_qty"),
                            rs.getString("uom"),
                            serials,
                            rs.getString("note"));
                },
                countId);
    }

    private void requireWarehouse(UUID factoryId, UUID warehouseId, String perm) {
        if (!scope.current().canWarehouse(perm, factoryId, warehouseId)) {
            throw new AccessDeniedException("Missing " + perm + " for this warehouse");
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
