package com.pms.procurement;

import com.pms.approval.ApprovalService;
import com.pms.approval.ApprovalSubmitCommand;
import com.pms.item.ItemInfo;
import com.pms.item.ItemQuery;
import com.pms.item.UomService;
import com.pms.platform.audit.AuditService;
import com.pms.platform.audit.AuditablePrincipal;
import com.pms.platform.idempotency.Idempotency;
import com.pms.platform.idempotency.IdempotencyService;
import com.pms.platform.numbering.NumberingService;
import com.pms.platform.scope.FactoryDirectory;
import com.pms.platform.scope.ScopeContext;
import com.pms.platform.scope.ScopeGuard;
import com.pms.platform.web.BusinessRuleException;
import com.pms.platform.web.ConflictException;
import com.pms.platform.web.NotFoundException;
import jakarta.persistence.criteria.Predicate;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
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
class PurchaseOrderService {

    static final String VIEW = "PROC_VIEW", MANAGE = "PROC_MANAGE", APPROVE = "PROC_APPROVE";
    private static final int SCALE = 4;

    private final PurchaseOrderRepository orders;
    private final JdbcTemplate jdbc;
    private final ItemQuery items;
    private final UomService uoms;
    private final SupplierQuery suppliers;
    private final FactoryDirectory factories;
    private final NumberingService numbering;
    private final ScopeGuard scope;
    private final AuditService audit;
    private final Clock clock;
    private final ApprovalService approvals;
    private final IdempotencyService idempotency;

    PurchaseOrderService(PurchaseOrderRepository orders, JdbcTemplate jdbc, ItemQuery items, UomService uoms, SupplierQuery suppliers,
                         FactoryDirectory factories, NumberingService numbering, ScopeGuard scope, AuditService audit, Clock clock,
                         ApprovalService approvals, IdempotencyService idempotency) {
        this.orders = orders;
        this.jdbc = jdbc;
        this.items = items;
        this.uoms = uoms;
        this.suppliers = suppliers;
        this.factories = factories;
        this.numbering = numbering;
        this.scope = scope;
        this.audit = audit;
        this.clock = clock;
        this.approvals = approvals;
        this.idempotency = idempotency;
    }

    // ------------------------------------------------------------ queries
    @Transactional(readOnly = true)
    List<PoSummary> list(String status, UUID factoryId, UUID supplierId, int limit) {
        ScopeContext ctx = scope.current();
        PurchaseOrderStatus statusFilter = status == null || status.isBlank() ? null : parseStatus(status);
        Specification<PurchaseOrder> spec = (root, q, cb) -> {
            if (ctx.factoryIds(VIEW).isEmpty()) return cb.disjunction();
            List<Predicate> all = new ArrayList<>();
            all.add(root.get("factoryId").in(ctx.factoryIds(VIEW)));
            if (statusFilter != null) all.add(cb.equal(root.get("status"), statusFilter));
            if (factoryId != null) all.add(cb.equal(root.get("factoryId"), factoryId));
            if (supplierId != null) all.add(cb.equal(root.get("supplierId"), supplierId));
            return cb.and(all.toArray(Predicate[]::new));
        };
        return orders.findAll(spec, PageRequest.of(0, Math.max(1, Math.min(limit, 500)), Sort.by(Sort.Direction.DESC, "createdAt"))).stream()
                .map(p -> new PoSummary(p.getId(), p.getNo(), p.getFactoryId(), p.getSupplierId(), supplierCode(p.getSupplierId()), p.getStatus().name(),
                        p.getExpectedDate(), jdbc.queryForObject("select count(*) from proc.purchase_order_line where po_id = ?", Integer.class, p.getId()), p.getCreatedAt()))
                .toList();
    }

    @Transactional(readOnly = true)
    PoResponse get(UUID id) {
        PurchaseOrder p = load(id);
        requireVisible(p);
        return toResponse(p);
    }

    // ------------------------------------------------------------ commands
    /** {@code commandId} is the client's Idempotency-Key (optional for drafts created from the web): a repeat returns the original order and changes nothing. */
    PoResponse create(PoRequest req, UUID commandId) {
        require(req.factoryId(), MANAGE);
        if (commandId != null) {
            Idempotency.lock(jdbc, "po-create", commandId);
            var existing = orders.findByCommandId(commandId);
            if (existing.isPresent()) {
                PurchaseOrder e = existing.get();
                if (!currentStaff().equals(e.getCreatedBy()) || !e.getFactoryId().equals(req.factoryId()) || !e.getSupplierId().equals(req.supplierId())) {
                    throw new ConflictException("IDEMPOTENCY_KEY_REUSED", "This Idempotency-Key was already used for a different request");
                }
                idempotency.checkOrRecordFingerprint("po.create", commandId, req, "purchase_order", e.getId(), 201, toResponse(e));
                return toResponse(e).asDuplicate();
            }
        }
        validate(req.factoryId(), req);
        FactoryDirectory.FactoryRef ref = factories.find(req.factoryId()).orElseThrow(() -> new NotFoundException("Factory not found"));
        PurchaseOrder p = new PurchaseOrder();
        p.setNo(numbering.next(ref.id(), ref.code(), "PO", ZoneId.of(ref.timezone())));
        apply(p, req);
        p.setCommandId(commandId);
        p = orders.saveAndFlush(p);
        insertLines(p.getId(), req.lines());
        PoResponse created = toResponse(p);
        idempotency.checkOrRecordFingerprint("po.create", commandId, req, "purchase_order", p.getId(), 201, created);
        audit.record("PO_CREATED", "purchase_order", p.getId(), p.getFactoryId(), null, created);
        return created;
    }

    PoResponse update(UUID id, PoRequest req) {
        PurchaseOrder p = lock(id);
        require(p.getFactoryId(), MANAGE);
        requireCreator(p);
        requireStatus(p, PurchaseOrderStatus.DRAFT, "Only a draft can be edited");
        if (!req.factoryId().equals(p.getFactoryId())) {
            throw new BusinessRuleException("The factory of a purchase order cannot change");
        }
        validate(p.getFactoryId(), req);
        PoResponse before = toResponse(p);
        apply(p, req);
        p = orders.saveAndFlush(p);
        jdbc.update("delete from proc.purchase_order_line where po_id = ?", id);
        insertLines(id, req.lines());
        audit.record("PO_UPDATED", "purchase_order", id, p.getFactoryId(), before, toResponse(p));
        return toResponse(p);
    }

    PoResponse submit(UUID id) {
        PurchaseOrder p = lock(id);
        require(p.getFactoryId(), MANAGE);
        requireCreator(p);
        requireStatus(p, PurchaseOrderStatus.DRAFT, "Only a draft can be submitted");
        validateStored(p);
        p.setStatus(PurchaseOrderStatus.SUBMITTED);
        p.setSubmittedBy(currentStaff());
        transition("PO_SUBMITTED", p);
        List<OpenLine> lines = openLines(id);
        BigDecimal qtyAbs = lines.stream().map(OpenLine::orderedBase).reduce(BigDecimal.ZERO, BigDecimal::add);
        approvals.submit(new ApprovalSubmitCommand(
                "PURCHASE_ORDER", id, p.getNo(), p.getFactoryId(), null,
                p.getSubmittedBy(), Map.of("qty_abs", qtyAbs, "line_count", lines.size()), null));
        return toResponse(load(id));
    }

    PoResponse approve(UUID id, String note) {
        PurchaseOrder p = lock(id);
        require(p.getFactoryId(), APPROVE);
        requireStatus(p, PurchaseOrderStatus.SUBMITTED, "Only a submitted purchase order can be approved");
        approvals.approveByDocument("PURCHASE_ORDER", id, note, "WEB", null);
        return toResponse(load(id));
    }

    PoResponse reject(UUID id, String note) {
        PurchaseOrder p = lock(id);
        require(p.getFactoryId(), APPROVE);
        requireStatus(p, PurchaseOrderStatus.SUBMITTED, "Only a submitted purchase order can be rejected");
        approvals.rejectByDocument("PURCHASE_ORDER", id, note, "WEB", null);
        return toResponse(load(id));
    }

    PoResponse cancel(UUID id) {
        PurchaseOrder p = lock(id);
        require(p.getFactoryId(), MANAGE);
        requireCreator(p);
        PurchaseOrderStatus s = p.getStatus();
        if (s != PurchaseOrderStatus.DRAFT && s != PurchaseOrderStatus.SUBMITTED && s != PurchaseOrderStatus.APPROVED) {
            throw new ConflictException("Only a draft, submitted or approved purchase order can be cancelled (current status: " + s + ")");
        }
        if (anyReceived(id)) {
            throw new ConflictException("Goods were already received against this purchase order; close it instead");
        }
        if (s == PurchaseOrderStatus.SUBMITTED) {
            approvals.cancelByDocumentIfPending("PURCHASE_ORDER", id, "Cancelled by creator");
        }
        completeCancellation(id);
        return toResponse(load(id));
    }

    void completeApproval(UUID id, UUID decidedBy, String note) {
        PurchaseOrder p = lockUnchecked(id);
        requireStatus(p, PurchaseOrderStatus.SUBMITTED, "Only a submitted purchase order can be approved");
        validateStored(p);
        decide(p, PurchaseOrderStatus.APPROVED, decidedBy, note);
        transition("PO_APPROVED", p);
    }

    void completeRejection(UUID id, UUID decidedBy, String reason) {
        PurchaseOrder p = lockUnchecked(id);
        requireStatus(p, PurchaseOrderStatus.SUBMITTED, "Only a submitted purchase order can be rejected");
        decide(p, PurchaseOrderStatus.REJECTED, decidedBy, reason);
        transition("PO_REJECTED", p);
    }

    void completeCancellation(UUID id) {
        PurchaseOrder p = lockUnchecked(id);
        if (p.getStatus() == PurchaseOrderStatus.CANCELLED) {
            return;
        }
        PurchaseOrderStatus s = p.getStatus();
        if (s != PurchaseOrderStatus.DRAFT && s != PurchaseOrderStatus.SUBMITTED && s != PurchaseOrderStatus.APPROVED) {
            throw new ConflictException("Only a draft, submitted or approved purchase order can be cancelled (current status: " + s + ")");
        }
        if (anyReceived(id)) {
            throw new ConflictException("Goods were already received against this purchase order; close it instead");
        }
        p.setStatus(PurchaseOrderStatus.CANCELLED);
        transition("PO_CANCELLED", p);
    }

    PoResponse close(UUID id) {
        PurchaseOrder p = lock(id);
        require(p.getFactoryId(), MANAGE);
        requireStatus(p, PurchaseOrderStatus.PARTIAL, "Only a partially received purchase order can be closed");
        p.setStatus(PurchaseOrderStatus.CLOSED);
        return transition("PO_CLOSED", p);
    }

    // ------------------------------------------------------------ hooks for goods receipts (same module)
    /** orderedBase / receivedBase are in the item's base unit, so progress never drifts through unit rounding. */
    record OpenLine(UUID id, int lineNo, UUID itemId, BigDecimal qty, String uom, BigDecimal receivedQty, BigDecimal orderedBase, BigDecimal receivedBase) { }
    record LockedPo(UUID id, UUID factoryId, UUID supplierId, PurchaseOrderStatus status, List<OpenLine> lines) { }

    /** Locks the PO header (serializing concurrent receipts) and returns its lines; callers must run in a transaction. */
    LockedPo lockForReceipt(UUID poId) {
        PurchaseOrder p = lockUnchecked(poId); // the receipt's own warehouse scope already gated the caller (warehouse-only clerks hold no PROC_VIEW)
        return new LockedPo(p.getId(), p.getFactoryId(), p.getSupplierId(), p.getStatus(), openLines(poId));
    }

    /** Read without locking, for save-time validation of a receipt. */
    LockedPo peek(UUID poId) {
        PurchaseOrder p = load(poId);
        return new LockedPo(p.getId(), p.getFactoryId(), p.getSupplierId(), p.getStatus(), openLines(poId));
    }

    /** Adds received quantities (in each line's item base unit) and moves the PO to PARTIAL or CLOSED. Caller holds the lock. */
    void applyReceived(UUID poId, Map<UUID, BigDecimal> receivedBaseByLine) {
        PurchaseOrder p = lockUnchecked(poId);
        for (OpenLine l : openLines(poId)) {
            BigDecimal add = receivedBaseByLine.get(l.id());
            if (add == null) continue;
            BigDecimal base = l.receivedBase().add(add);
            ItemInfo item = items.find(l.itemId()).orElseThrow();
            jdbc.update("update proc.purchase_order_line set received_base = ?, received_qty = ? where id = ?", base,
                    uoms.convert(l.itemId(), base, item.baseUom(), l.uom(), SCALE), l.id());
        }
        boolean complete = openLines(poId).stream().allMatch(l -> l.receivedBase().compareTo(l.orderedBase()) >= 0);
        p.setStatus(complete ? PurchaseOrderStatus.CLOSED : PurchaseOrderStatus.PARTIAL);
        orders.saveAndFlush(p);
        audit.record(complete ? "PO_CLOSED" : "PO_PARTIALLY_RECEIVED", "purchase_order", poId, p.getFactoryId(), null, Map.of("status", p.getStatus().name()));
    }

    // ------------------------------------------------------------ rules
    private void require(UUID factoryId, String permission) {
        ScopeContext ctx = scope.current();
        if (!ctx.can(VIEW, factoryId)) {
            throw new NotFoundException("Factory not found");
        }
        if (!ctx.can(permission, factoryId)) {
            throw new AccessDeniedException("Missing " + permission + " for this factory");
        }
    }

    private void requireVisible(PurchaseOrder p) {
        if (!scope.current().can(VIEW, p.getFactoryId())) {
            throw new NotFoundException("Purchase order not found");
        }
    }

    private void requireCreator(PurchaseOrder p) {
        if (!currentStaff().equals(p.getCreatedBy())) {
            throw new AccessDeniedException("Only the person who created the purchase order can do this");
        }
    }

    private static void requireStatus(PurchaseOrder p, PurchaseOrderStatus expected, String message) {
        if (p.getStatus() != expected) {
            throw new ConflictException(message + " (current status: " + p.getStatus() + ")");
        }
    }

    private void decide(PurchaseOrder p, PurchaseOrderStatus status, UUID decidedBy, String note) {
        p.setStatus(status);
        p.setApprovedBy(decidedBy);
        p.setDecidedAt(Instant.now(clock));
        p.setDecisionNote(note == null || note.isBlank() ? null : note.trim());
    }

    private PoResponse transition(String action, PurchaseOrder p) {
        p = orders.saveAndFlush(p);
        PoResponse res = toResponse(p);
        audit.record(action, "purchase_order", p.getId(), p.getFactoryId(), null, res);
        return res;
    }

    private boolean anyReceived(UUID poId) {
        return jdbc.queryForObject("select count(*) from proc.purchase_order_line where po_id = ? and (received_base > 0 or received_qty > 0)", Integer.class, poId) > 0;
    }

    /** Supplier must be active, every item active in the factory, quantity positive and the unit convertible to the item's base unit. */
    private void validate(UUID factoryId, PoRequest req) {
        checkSupplier(req.supplierId());
        int no = 1;
        for (PoLineRequest l : req.lines()) {
            checkLine(factoryId, no++, l.itemId(), l.qty(), l.uom());
        }
    }

    private void validateStored(PurchaseOrder p) {
        checkSupplier(p.getSupplierId());
        for (OpenLine l : openLines(p.getId())) {
            checkLine(p.getFactoryId(), l.lineNo(), l.itemId(), l.qty(), l.uom());
        }
    }

    private void checkSupplier(UUID supplierId) {
        SupplierQuery.SupplierInfo s = suppliers.find(supplierId).orElseThrow(() -> new BusinessRuleException("Supplier not found"));
        if (!s.active()) {
            throw new BusinessRuleException("Supplier " + s.code() + " is inactive");
        }
    }

    private void checkLine(UUID factoryId, int lineNo, UUID itemId, BigDecimal qty, String uom) {
        try {
            if (qty.signum() <= 0) {
                throw new BusinessRuleException("The quantity must be greater than zero");
            }
            ItemInfo item = items.find(itemId).orElseThrow(() -> new BusinessRuleException("Item not found"));
            if (!items.isActiveInFactory(itemId, factoryId)) {
                throw new BusinessRuleException("Item " + item.code() + " is not active in this factory");
            }
            uoms.convert(itemId, qty, uom.toUpperCase(), item.baseUom(), SCALE);
        } catch (BusinessRuleException e) {
            throw new BusinessRuleException("Line " + lineNo + ": " + e.getMessage());
        }
    }

    // ------------------------------------------------------------ persistence helpers
    private PurchaseOrder load(UUID id) {
        return orders.findById(id).orElseThrow(() -> new NotFoundException("Purchase order not found"));
    }

    /** Locked load; out-of-scope orders are 404 before anything else is revealed. */
    private PurchaseOrder lock(UUID id) {
        PurchaseOrder p = orders.lockById(id).orElseThrow(() -> new NotFoundException("Purchase order not found"));
        requireVisible(p);
        return p;
    }

    private PurchaseOrder lockUnchecked(UUID id) {
        return orders.lockById(id).orElseThrow(() -> new NotFoundException("Purchase order not found"));
    }

    /** Header facts for the receipt form, readable by receivers without PROC_VIEW. */
    String numberOf(UUID poId) {
        return jdbc.queryForObject("select no from proc.purchase_order where id = ?", String.class, poId);
    }

    private void apply(PurchaseOrder p, PoRequest req) {
        p.setFactoryId(req.factoryId());
        p.setSupplierId(req.supplierId());
        p.setExpectedDate(req.expectedDate());
        p.setCurrency(req.currency() == null || req.currency().isBlank() ? null : req.currency().toUpperCase());
        p.setNote(req.note() == null || req.note().isBlank() ? null : req.note().trim());
    }

    private void insertLines(UUID poId, List<PoLineRequest> lines) {
        int no = 1;
        for (PoLineRequest l : lines) {
            jdbc.update("insert into proc.purchase_order_line(id, po_id, line_no, item_id, qty, uom) values (?, ?, ?, ?, ?, ?)",
                    UUID.randomUUID(), poId, no++, l.itemId(), l.qty(), l.uom().toUpperCase());
        }
    }

    private List<OpenLine> openLines(UUID poId) {
        return jdbc.query("select id, line_no, item_id, qty, uom, received_qty, received_base from proc.purchase_order_line where po_id = ? order by line_no",
                (rs, n) -> {
                    UUID itemId = rs.getObject("item_id", UUID.class);
                    BigDecimal qty = rs.getBigDecimal("qty");
                    String uom = rs.getString("uom");
                    String base = items.find(itemId).map(ItemInfo::baseUom).orElse(uom);
                    return new OpenLine(rs.getObject("id", UUID.class), rs.getInt("line_no"), itemId, qty, uom, rs.getBigDecimal("received_qty"),
                            uoms.convert(itemId, qty, uom, base, SCALE), rs.getBigDecimal("received_base"));
                }, poId);
    }

    private String supplierCode(UUID supplierId) {
        return suppliers.find(supplierId).map(SupplierQuery.SupplierInfo::code).orElse("?");
    }

    private PoResponse toResponse(PurchaseOrder p) {
        List<PoLineResponse> lines = jdbc.query("""
                select l.id, l.line_no, l.item_id, i.code, i.name, l.qty, l.uom, l.received_qty
                  from proc.purchase_order_line l join item.item i on i.id = l.item_id where l.po_id = ? order by l.line_no""",
                (rs, n) -> new PoLineResponse(rs.getObject("id", UUID.class), rs.getInt("line_no"), rs.getObject("item_id", UUID.class), rs.getString("code"),
                        rs.getString("name"), rs.getBigDecimal("qty"), rs.getString("uom"), rs.getBigDecimal("received_qty")), p.getId());
        return new PoResponse(p.getId(), p.getNo(), p.getFactoryId(), p.getSupplierId(), supplierCode(p.getSupplierId()), p.getStatus().name(), p.getCurrency(),
                p.getExpectedDate(), p.getNote(), p.getCreatedBy(), p.getSubmittedBy(), p.getApprovedBy(), p.getDecidedAt(), p.getDecisionNote(),
                p.getVersion() == null ? 0 : p.getVersion(), lines, false);
    }

    private static PurchaseOrderStatus parseStatus(String s) {
        try {
            return PurchaseOrderStatus.valueOf(s.toUpperCase());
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
