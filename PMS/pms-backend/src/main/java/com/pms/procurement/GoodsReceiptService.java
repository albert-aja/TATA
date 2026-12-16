package com.pms.procurement;

import com.pms.inventory.InventoryClass;
import com.pms.inventory.InventoryPostingService;
import com.pms.inventory.LotSpec;
import com.pms.inventory.MovementKind;
import com.pms.inventory.PostingCommand;
import com.pms.inventory.PostingResult;
import com.pms.item.ItemInfo;
import com.pms.item.ItemQuery;
import com.pms.item.UomService;
import com.pms.platform.audit.AuditService;
import com.pms.platform.audit.AuditablePrincipal;
import com.pms.platform.idempotency.Idempotency;
import com.pms.platform.idempotency.IdempotencyService;
import com.pms.platform.numbering.NumberingService;
import com.pms.platform.qc.IncomingQcGate;
import com.pms.platform.scope.FactoryDirectory;
import com.pms.platform.scope.LocationDirectory;
import com.pms.platform.scope.ScopeCatalog;
import com.pms.platform.scope.ScopeContext;
import com.pms.platform.scope.ScopeGuard;
import com.pms.platform.web.BusinessRuleException;
import com.pms.platform.web.ConflictException;
import com.pms.platform.web.NotFoundException;
import jakarta.persistence.criteria.Predicate;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
class GoodsReceiptService {

    private static final String VIEW = "PROC_VIEW", RECEIVE = "INV_RECEIVE";
    private static final int SCALE = 4;

    private final GoodsReceiptRepository receipts;
    private final PurchaseOrderService orders;
    private final SupplierQuery suppliers;
    private final JdbcTemplate jdbc;
    private final ItemQuery items;
    private final UomService uoms;
    private final ScopeCatalog catalog;
    private final LocationDirectory locations;
    private final FactoryDirectory factories;
    private final NumberingService numbering;
    private final InventoryPostingService posting;
    private final ScopeGuard scope;
    private final AuditService audit;
    private final Clock clock;
    private final ObjectProvider<IncomingQcGate> incomingQcGate;
    private final IdempotencyService idempotency;

    GoodsReceiptService(GoodsReceiptRepository receipts, PurchaseOrderService orders, SupplierQuery suppliers, JdbcTemplate jdbc, ItemQuery items, UomService uoms,
                        ScopeCatalog catalog, LocationDirectory locations, FactoryDirectory factories, NumberingService numbering,
                        InventoryPostingService posting, ScopeGuard scope, AuditService audit, Clock clock,
                        ObjectProvider<IncomingQcGate> incomingQcGate, IdempotencyService idempotency) {
        this.receipts = receipts;
        this.orders = orders;
        this.suppliers = suppliers;
        this.jdbc = jdbc;
        this.items = items;
        this.uoms = uoms;
        this.catalog = catalog;
        this.locations = locations;
        this.factories = factories;
        this.numbering = numbering;
        this.posting = posting;
        this.scope = scope;
        this.audit = audit;
        this.clock = clock;
        this.incomingQcGate = incomingQcGate;
        this.idempotency = idempotency;
    }

    // ------------------------------------------------------------ queries
    @Transactional(readOnly = true)
    List<ReceiptSummary> list(String status, UUID warehouseId, UUID poId, int limit) {
        ScopeContext ctx = scope.current();
        GoodsReceiptStatus statusFilter = status == null || status.isBlank() ? null : parseStatus(status);
        Specification<GoodsReceipt> spec = (root, q, cb) -> {
            List<Predicate> visible = new ArrayList<>();
            if (!ctx.factoryIds(VIEW).isEmpty()) visible.add(root.get("factoryId").in(ctx.factoryIds(VIEW)));
            if (!ctx.warehouseIds(VIEW).isEmpty()) visible.add(root.get("warehouseId").in(ctx.warehouseIds(VIEW)));
            if (visible.isEmpty()) return cb.disjunction();
            List<Predicate> all = new ArrayList<>();
            all.add(cb.or(visible.toArray(Predicate[]::new)));
            if (statusFilter != null) all.add(cb.equal(root.get("status"), statusFilter));
            if (warehouseId != null) all.add(cb.equal(root.get("warehouseId"), warehouseId));
            if (poId != null) all.add(cb.equal(root.get("poId"), poId));
            return cb.and(all.toArray(Predicate[]::new));
        };
        return receipts.findAll(spec, PageRequest.of(0, Math.max(1, Math.min(limit, 500)), Sort.by(Sort.Direction.DESC, "createdAt"))).stream()
                .map(g -> new ReceiptSummary(g.getId(), g.getNo(), g.getFactoryId(), g.getWarehouseId(), g.getPoId(), g.getSupplierId(), supplierCode(g.getSupplierId()),
                        g.getStatus().name(), jdbc.queryForObject("select count(*) from proc.goods_receipt_line where receipt_id = ?", Integer.class, g.getId()), g.getCreatedAt()))
                .toList();
    }

    @Transactional(readOnly = true)
    ReceiptResponse get(UUID id) {
        GoodsReceipt g = load(id);
        requireVisible(g);
        return toResponse(g);
    }

    // ------------------------------------------------------------ commands
    /** {@code commandId} is the client's Idempotency-Key (optional for drafts created from the web): a repeat returns the original receipt and changes nothing. */
    ReceiptResponse create(ReceiptRequest req, UUID commandId) {
        UUID factoryId = catalog.factoryOfWarehouse(req.warehouseId()).orElseThrow(() -> new NotFoundException("Warehouse not found"));
        require(factoryId, req.warehouseId());
        if (commandId != null) {
            Idempotency.lock(jdbc, "grn-create", commandId);
            var existing = receipts.findByCommandId(commandId);
            if (existing.isPresent()) {
                GoodsReceipt e = existing.get();
                if (!currentStaff().equals(e.getCreatedBy()) || !e.getWarehouseId().equals(req.warehouseId()) || !java.util.Objects.equals(e.getPoId(), req.poId())) {
                    throw new ConflictException("IDEMPOTENCY_KEY_REUSED", "This Idempotency-Key was already used for a different request");
                }
                idempotency.checkOrRecordFingerprint("grn.create", commandId, req, "goods_receipt", e.getId(), 201, toResponse(e));
                return toResponse(e).asDuplicate();
            }
        }
        List<Line> lines = parse(req.lines());
        Header h = resolveHeader(factoryId, req);
        validate(factoryId, req.warehouseId(), h.po(), lines, false);
        FactoryDirectory.FactoryRef ref = factories.find(factoryId).orElseThrow(() -> new NotFoundException("Factory not found"));
        GoodsReceipt g = new GoodsReceipt();
        g.setNo(numbering.next(ref.id(), ref.code(), "GRN", ZoneId.of(ref.timezone())));
        g.setFactoryId(factoryId);
        g.setWarehouseId(req.warehouseId());
        g.setPoId(h.po() == null ? null : h.po().id());
        g.setSupplierId(h.supplierId());
        g.setDeliveryNoteNo(SupplierService.blankToNull(req.deliveryNoteNo()));
        g.setCommandId(commandId);
        g = receipts.saveAndFlush(g);
        insertLines(g.getId(), lines);
        ReceiptResponse created = toResponse(g);
        idempotency.checkOrRecordFingerprint("grn.create", commandId, req, "goods_receipt", g.getId(), 201, created);
        audit.record("GOODS_RECEIPT_CREATED", "goods_receipt", g.getId(), factoryId, null, created);
        return created;
    }

    ReceiptResponse update(UUID id, ReceiptRequest req) {
        GoodsReceipt g = lock(id);
        require(g.getFactoryId(), g.getWarehouseId());
        requireCreator(g);
        requireDraft(g, "Only a draft can be edited");
        if (!req.warehouseId().equals(g.getWarehouseId())) {
            throw new BusinessRuleException("The warehouse of a receipt cannot change");
        }
        List<Line> lines = parse(req.lines());
        Header h = resolveHeader(g.getFactoryId(), req);
        validate(g.getFactoryId(), g.getWarehouseId(), h.po(), lines, false);
        ReceiptResponse before = toResponse(g);
        g.setPoId(h.po() == null ? null : h.po().id());
        g.setSupplierId(h.supplierId());
        g.setDeliveryNoteNo(SupplierService.blankToNull(req.deliveryNoteNo()));
        g = receipts.saveAndFlush(g);
        jdbc.update("delete from proc.goods_receipt_line where receipt_id = ?", id);
        insertLines(id, lines);
        audit.record("GOODS_RECEIPT_UPDATED", "goods_receipt", id, g.getFactoryId(), before, toResponse(g));
        return toResponse(g);
    }

    ReceiptResponse cancel(UUID id) {
        GoodsReceipt g = lock(id);
        require(g.getFactoryId(), g.getWarehouseId());
        requireCreator(g);
        requireDraft(g, "Only a draft can be cancelled");
        g.setStatus(GoodsReceiptStatus.CANCELLED);
        g = receipts.saveAndFlush(g);
        audit.record("GOODS_RECEIPT_CANCELLED", "goods_receipt", id, g.getFactoryId(), null, toResponse(g));
        return toResponse(g);
    }

    /** Posting changes stock, so the client's Idempotency-Key is mandatory: a repeat of the same key returns the posted receipt with {@code duplicate = true}. */
    ReceiptResponse post(UUID id, UUID commandId) {
        Idempotency.lock(jdbc, "grn-post", commandId);
        GoodsReceipt g = lock(id);
        require(g.getFactoryId(), g.getWarehouseId());
        if (g.getStatus() == GoodsReceiptStatus.POSTED && commandId.equals(g.getPostCommandId())) {
            if (!currentStaff().equals(g.getPostedBy())) {
                throw new ConflictException("This Idempotency-Key was already used by someone else");
            }
            return toResponse(g).asDuplicate();
        }
        if (receipts.existsByPostCommandIdAndIdNot(commandId, id)) {
            throw new ConflictException("This Idempotency-Key was already used for a different receipt");
        }
        requireDraft(g, "Only a draft can be posted");
        List<Line> lines = storedLines(id);
        PurchaseOrderService.LockedPo po = g.getPoId() == null ? null : orders.lockForReceipt(g.getPoId());
        if (po != null) {
            checkSupplierMatches(po, g.getSupplierId());
        }
        checkSupplier(g.getSupplierId());
        Map<UUID, BigDecimal> receivedByPoLine = validate(g.getFactoryId(), g.getWarehouseId(), po, lines, true);

        IncomingQcGate qcGate = incomingQcGate.getIfAvailable();
        List<Line> ordered = new ArrayList<>(lines);
        ordered.sort(postingOrder()); // global lock order over balance keys, as in adjustments
        for (Line l : ordered) {
            try {
                ItemInfo item = items.find(l.itemId()).orElseThrow(() -> new BusinessRuleException("Item not found"));
                boolean needsQc = item.lotTracked() && qcGate != null && qcGate.requiresIncomingQc(item.id(), item.categoryId());
                PostingResult pr = posting.post(command(g.getFactoryId(), g.getWarehouseId(), id, l, needsQc ? "QUARANTINE" : "AVAILABLE"));
                String qcStatus = needsQc ? "PENDING" : "NOT_REQUIRED";
                jdbc.update("update proc.goods_receipt_line set lot_id = ?, qc_status = ? where id = ?", pr.lotId(), qcStatus, l.id());
                if (needsQc && pr.lotId() != null) {
                    qcGate.openIncomingInspection(g.getFactoryId(), l.id(), l.itemId(), pr.lotId(), l.lotNo(), l.qty(), l.uom());
                }
            } catch (BusinessRuleException e) {
                throw new BusinessRuleException("Line " + l.lineNo() + ": " + e.getMessage());
            }
        }
        if (po != null) {
            orders.applyReceived(po.id(), receivedByPoLine);
        }
        g.setStatus(GoodsReceiptStatus.POSTED);
        g.setPostedBy(currentStaff());
        g.setPostedAt(Instant.now(clock));
        g.setPostCommandId(commandId);
        g = receipts.saveAndFlush(g);
        ReceiptResponse res = toResponse(g);
        audit.record("GOODS_RECEIPT_POSTED", "goods_receipt", id, g.getFactoryId(), null, res);
        return res;
    }

    // ------------------------------------------------------------ rules
    private record Header(PurchaseOrderService.LockedPo po, UUID supplierId) { }

    /** Without a PO the supplier is mandatory; with a PO it comes from the PO and the PO must be open for receiving in this factory. */
    private Header resolveHeader(UUID factoryId, ReceiptRequest req) {
        if (req.poId() == null) {
            if (req.supplierId() == null) {
                throw new BusinessRuleException("A supplier is required when the receipt has no purchase order");
            }
            checkSupplier(req.supplierId());
            return new Header(null, req.supplierId());
        }
        PurchaseOrderService.LockedPo po;
        try {
            po = orders.peek(req.poId());
        } catch (NotFoundException e) {
            throw new BusinessRuleException("Purchase order not found");
        }
        // the caller already holds INV_RECEIVE on a warehouse of this factory, so a PO of the same factory is fair game (warehouse-only clerks receive too)
        if (!po.factoryId().equals(factoryId)) {
            throw new BusinessRuleException("Purchase order not found");
        }
        checkSupplierMatches(po, req.supplierId() == null ? po.supplierId() : req.supplierId());
        checkSupplier(po.supplierId());
        return new Header(po, po.supplierId());
    }

    private void checkSupplierMatches(PurchaseOrderService.LockedPo po, UUID supplierId) {
        if (!po.supplierId().equals(supplierId)) {
            throw new BusinessRuleException("The supplier does not match the purchase order");
        }
    }

    private void checkSupplier(UUID supplierId) {
        SupplierQuery.SupplierInfo s = suppliers.find(supplierId).orElseThrow(() -> new BusinessRuleException("Supplier not found"));
        if (!s.active()) {
            throw new BusinessRuleException("Supplier " + s.code() + " is inactive");
        }
    }

    /**
     * Dry-runs everything posting would check (PO state, item belongs to PO line, open quantity, tracking, units, locations).
     * Returns the received quantity per PO line in the item's base unit. {@code po} must be the locked copy when called from post.
     */
    private Map<UUID, BigDecimal> validate(UUID factoryId, UUID warehouseId, PurchaseOrderService.LockedPo po, List<Line> lines, boolean atPost) {
        if (po != null && po.status() != PurchaseOrderStatus.APPROVED && po.status() != PurchaseOrderStatus.PARTIAL) {
            throw new BusinessRuleException("Purchase order is " + po.status() + ": goods can only be received against an approved or partially received order");
        }
        Map<UUID, PurchaseOrderService.OpenLine> poLines = new HashMap<>();
        if (po != null) po.lines().forEach(l -> poLines.put(l.id(), l));
        Map<UUID, BigDecimal> received = new HashMap<>();
        java.util.Set<String> seenSerials = new java.util.HashSet<>();
        Map<String, List<Instant>> lotDates = new HashMap<>();
        for (Line l : lines) {
            try {
                for (String sn : l.serials()) {
                    if (!seenSerials.add(l.itemId() + "|" + sn)) {
                        throw new BusinessRuleException("Serial number " + sn + " appears more than once on this receipt");
                    }
                }
                if (l.lotNo() != null) {
                    List<Instant> dates = java.util.Arrays.asList(l.manufacturedAt(), l.expiresAt());
                    List<Instant> before = lotDates.putIfAbsent(l.itemId() + "|" + l.lotNo(), dates);
                    if (before != null && !before.equals(dates)) {
                        throw new BusinessRuleException("Lot " + l.lotNo() + " has different dates on two lines of this receipt");
                    }
                }
                if (po == null && l.poLineId() != null) {
                    throw new BusinessRuleException("A purchase order line was given but the receipt has no purchase order");
                }
                if (po != null) {
                    PurchaseOrderService.OpenLine pl = l.poLineId() == null ? null : poLines.get(l.poLineId());
                    if (pl == null) {
                        throw new BusinessRuleException("The line must refer to a line of purchase order " + (l.poLineId() == null ? "(poLineId missing)" : "(unknown poLineId)"));
                    }
                    if (!pl.itemId().equals(l.itemId())) {
                        throw new BusinessRuleException("The item does not match the purchase order line");
                    }
                    received.merge(pl.id(), uoms.convert(l.itemId(), l.qty(), l.uom(), items.find(l.itemId()).orElseThrow().baseUom(), SCALE), BigDecimal::add);
                }
                posting.validate(command(factoryId, warehouseId, UUID.randomUUID(), l, "AVAILABLE"));
            } catch (BusinessRuleException e) {
                throw new BusinessRuleException("Line " + l.lineNo() + ": " + e.getMessage());
            }
        }
        received.forEach((lineId, qty) -> {
            PurchaseOrderService.OpenLine pl = poLines.get(lineId);
            BigDecimal open = pl.orderedBase().subtract(pl.receivedBase());
            if (qty.compareTo(open) > 0) {
                String base = items.find(pl.itemId()).orElseThrow().baseUom();
                throw new BusinessRuleException("Receiving " + qty.stripTrailingZeros().toPlainString() + " " + base + " exceeds the open quantity "
                        + open.stripTrailingZeros().toPlainString() + " " + base + " of purchase order line " + pl.lineNo());
            }
        });
        return received;
    }

    /** Open quantities of a PO for the receipt form. Needs INV_RECEIVE in a warehouse of the PO's factory; no PROC_VIEW required. */
    @Transactional(readOnly = true)
    PoReceiving poForReceiving(UUID poId) {
        PurchaseOrderService.LockedPo po;
        try {
            po = orders.peek(poId);
        } catch (NotFoundException e) {
            throw new NotFoundException("Purchase order not found");
        }
        ScopeContext ctx = scope.current();
        boolean mayReceive = ctx.can(RECEIVE, po.factoryId())
                || ctx.warehouseIds(RECEIVE).stream().anyMatch(w -> catalog.factoryOfWarehouse(w).map(po.factoryId()::equals).orElse(false));
        if (!mayReceive) {
            throw new NotFoundException("Purchase order not found");
        }
        List<PoReceivingLine> lines = new ArrayList<>();
        for (PurchaseOrderService.OpenLine l : po.lines()) {
            var item = items.find(l.itemId()).orElseThrow();
            lines.add(new PoReceivingLine(l.id(), l.lineNo(), l.itemId(), item.code(), item.name(), l.uom(), l.qty(),
                    l.orderedBase().subtract(l.receivedBase()).max(BigDecimal.ZERO), item.baseUom()));
        }
        return new PoReceiving(po.id(), orders.numberOf(poId), po.factoryId(), po.supplierId(), supplierCode(po.supplierId()), po.status().name(), lines);
    }

    private void require(UUID factoryId, UUID warehouseId) {
        ScopeContext ctx = scope.current();
        if (!ctx.canWarehouse(VIEW, factoryId, warehouseId)) {
            throw new NotFoundException("Warehouse not found");
        }
        if (!ctx.canWarehouse(RECEIVE, factoryId, warehouseId)) {
            throw new AccessDeniedException("Missing " + RECEIVE + " for this warehouse");
        }
    }

    private void requireVisible(GoodsReceipt g) {
        if (!scope.current().canWarehouse(VIEW, g.getFactoryId(), g.getWarehouseId())) {
            throw new NotFoundException("Goods receipt not found");
        }
    }

    private void requireCreator(GoodsReceipt g) {
        if (!currentStaff().equals(g.getCreatedBy())) {
            throw new AccessDeniedException("Only the person who created the receipt can do this");
        }
    }

    private static void requireDraft(GoodsReceipt g, String message) {
        if (g.getStatus() != GoodsReceiptStatus.DRAFT) {
            throw new ConflictException(message + " (current status: " + g.getStatus() + ")");
        }
    }

    // ------------------------------------------------------------ lines
    private record Line(UUID id, int lineNo, UUID poLineId, UUID itemId, UUID binId, BigDecimal qty, String uom, String lotNo, Instant manufacturedAt,
                        Instant expiresAt, InventoryClass inventoryClass, List<String> serials, UUID lotId, String qcStatus) { }

    private static List<Line> parse(List<ReceiptLineRequest> reqs) {
        List<Line> out = new ArrayList<>();
        int no = 1;
        for (ReceiptLineRequest r : reqs) {
            InventoryClass cls;
            try {
                cls = r.inventoryClass() == null || r.inventoryClass().isBlank() ? InventoryClass.RAW : InventoryClass.valueOf(r.inventoryClass().toUpperCase());
            } catch (IllegalArgumentException e) {
                throw new BusinessRuleException("Line " + no + ": unknown inventory class " + r.inventoryClass());
            }
            if (cls != InventoryClass.RAW && cls != InventoryClass.PACKAGING) {
                throw new BusinessRuleException("Line " + no + ": goods are received as RAW or PACKAGING");
            }
            List<String> serials = r.serials() == null ? List.of() : r.serials().stream().map(s -> s == null ? "" : s.trim()).toList();
            out.add(new Line(null, no++, r.poLineId(), r.itemId(), r.binId(), r.qty(), r.uom().toUpperCase(), SupplierService.blankToNull(r.lotNo()),
                    r.manufacturedAt(), r.expiresAt(), cls, serials, null, "NOT_REQUIRED"));
        }
        return out;
    }

    private PostingCommand command(UUID factoryId, UUID warehouseId, UUID docId, Line l, String initialLotStatus) {
        return new PostingCommand(factoryId, warehouseId, l.binId(), l.itemId(), l.inventoryClass(), MovementKind.RECEIPT, l.qty(), l.uom(),
                l.lotNo() == null ? null : new LotSpec(l.lotNo(), null, l.manufacturedAt(), l.expiresAt(), initialLotStatus),
                l.serials().isEmpty() ? null : l.serials(), "GOODS_RECEIPT", docId, String.valueOf(l.lineNo()), null, docId);
    }

    private static Comparator<Line> postingOrder() {
        Comparator<UUID> idOrder = Comparator.nullsFirst(Comparator.<UUID>naturalOrder());
        return Comparator.comparing(Line::itemId).thenComparing(Line::binId, idOrder)
                .thenComparing(Line::lotNo, Comparator.nullsFirst(Comparator.<String>naturalOrder()))
                .thenComparing(l -> l.inventoryClass().name()).thenComparingInt(Line::lineNo);
    }

    private void insertLines(UUID receiptId, List<Line> lines) {
        for (Line l : lines) {
            jdbc.update("""
                    insert into proc.goods_receipt_line(id, receipt_id, line_no, po_line_id, item_id, bin_id, lot_no, manufactured_at, expires_at, qty, uom, inventory_class, serials)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                    UUID.randomUUID(), receiptId, l.lineNo(), l.poLineId(), l.itemId(), l.binId(), l.lotNo(),
                    l.manufacturedAt() == null ? null : Timestamp.from(l.manufacturedAt()), l.expiresAt() == null ? null : Timestamp.from(l.expiresAt()),
                    l.qty(), l.uom(), l.inventoryClass().name(), l.serials().isEmpty() ? null : l.serials().toArray(new String[0]));
        }
    }

    private List<Line> storedLines(UUID receiptId) {
        return jdbc.query("""
                select id, line_no, po_line_id, item_id, bin_id, lot_no, manufactured_at, expires_at, qty, uom, inventory_class, serials, lot_id, qc_status
                  from proc.goods_receipt_line where receipt_id = ? order by line_no""", (rs, n) -> {
            java.sql.Array arr = rs.getArray("serials");
            Timestamp made = rs.getTimestamp("manufactured_at"), exp = rs.getTimestamp("expires_at");
            return new Line(rs.getObject("id", UUID.class), rs.getInt("line_no"), rs.getObject("po_line_id", UUID.class), rs.getObject("item_id", UUID.class), rs.getObject("bin_id", UUID.class),
                    rs.getBigDecimal("qty"), rs.getString("uom"), rs.getString("lot_no"), made == null ? null : made.toInstant(), exp == null ? null : exp.toInstant(),
                    InventoryClass.valueOf(rs.getString("inventory_class")), arr == null ? List.of() : Arrays.asList((String[]) arr.getArray()),
                    rs.getObject("lot_id", UUID.class), rs.getString("qc_status"));
        }, receiptId);
    }

    // ------------------------------------------------------------ persistence helpers
    private GoodsReceipt load(UUID id) {
        return receipts.findById(id).orElseThrow(() -> new NotFoundException("Goods receipt not found"));
    }

    private GoodsReceipt lock(UUID id) {
        GoodsReceipt g = receipts.lockById(id).orElseThrow(() -> new NotFoundException("Goods receipt not found"));
        requireVisible(g);
        return g;
    }

    private String supplierCode(UUID supplierId) {
        return suppliers.find(supplierId).map(SupplierQuery.SupplierInfo::code).orElse("?");
    }

    private ReceiptResponse toResponse(GoodsReceipt g) {
        List<ReceiptLineResponse> lines = new ArrayList<>();
        for (Line l : storedLines(g.getId())) {
            String code = items.find(l.itemId()).map(i -> i.code()).orElse("?");
            lines.add(new ReceiptLineResponse(l.id(), l.lineNo(), l.poLineId(), l.itemId(), code, l.binId(), l.lotNo(), l.manufacturedAt(), l.expiresAt(), l.qty(), l.uom(),
                    l.inventoryClass().name(), l.serials(), l.lotId(), l.qcStatus()));
        }
        String poNo = g.getPoId() == null ? null : jdbc.queryForObject("select no from proc.purchase_order where id = ?", String.class, g.getPoId());
        return new ReceiptResponse(g.getId(), g.getNo(), g.getFactoryId(), g.getWarehouseId(), g.getPoId(), poNo, g.getSupplierId(), supplierCode(g.getSupplierId()),
                g.getStatus().name(), g.getDeliveryNoteNo(), g.getCreatedBy(), g.getPostedBy(), g.getPostedAt(), g.getVersion() == null ? 0 : g.getVersion(), lines, false);
    }

    private static GoodsReceiptStatus parseStatus(String s) {
        try {
            return GoodsReceiptStatus.valueOf(s.toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new BusinessRuleException("Unknown status: " + s);
        }
    }

    private static UUID currentStaff() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof AuditablePrincipal a) {
            return a.auditId();
        }
        throw new AccessDeniedException("Not authenticated");
    }
}
