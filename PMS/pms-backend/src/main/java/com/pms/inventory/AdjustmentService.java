package com.pms.inventory;

import com.pms.approval.ApprovalService;
import com.pms.approval.ApprovalSubmitCommand;
import com.pms.item.ItemInfo;
import com.pms.item.ItemQuery;
import com.pms.platform.audit.AuditService;
import com.pms.platform.audit.AuditablePrincipal;
import com.pms.platform.numbering.NumberingService;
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
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Adjustments: DRAFT → SUBMITTED → (approved & POSTED | REJECTED); creator-only edit/submit/cancel; the approver can never be
 * the submitter. Approval posts every line through the posting service in the same transaction, so it is all-or-nothing.
 */
@Service
@Transactional
class AdjustmentService {

    private static final String VIEW = "INV_VIEW", ADJUST = "INV_ADJUST", APPROVE = "INV_ADJUST_APPROVE";

    private final AdjustmentRepository adjustments;
    private final JdbcTemplate jdbc;
    private final ItemQuery items;
    private final ScopeCatalog catalog;
    private final LocationDirectory locations;
    private final FactoryDirectory factories;
    private final NumberingService numbering;
    private final InventoryPostingService posting;
    private final ScopeGuard scope;
    private final AuditService audit;
    private final Clock clock;
    private final ApprovalService approvals;

    AdjustmentService(AdjustmentRepository adjustments, JdbcTemplate jdbc, ItemQuery items, ScopeCatalog catalog, LocationDirectory locations,
                      FactoryDirectory factories, NumberingService numbering, InventoryPostingService posting, ScopeGuard scope,
                      AuditService audit, Clock clock, ApprovalService approvals) {
        this.adjustments = adjustments;
        this.jdbc = jdbc;
        this.items = items;
        this.catalog = catalog;
        this.locations = locations;
        this.factories = factories;
        this.numbering = numbering;
        this.posting = posting;
        this.scope = scope;
        this.audit = audit;
        this.clock = clock;
        this.approvals = approvals;
    }

    // ------------------------------------------------------------ queries
    @Transactional(readOnly = true)
    List<AdjustmentSummary> list(String status, UUID warehouseId) {
        ScopeContext ctx = scope.current();
        AdjustmentStatus statusFilter = status == null || status.isBlank() ? null : parseStatus(status);
        Specification<Adjustment> spec = (root, q, cb) -> {
            List<Predicate> visible = new ArrayList<>();
            if (!ctx.factoryIds(VIEW).isEmpty()) visible.add(root.get("factoryId").in(ctx.factoryIds(VIEW)));
            if (!ctx.warehouseIds(VIEW).isEmpty()) visible.add(root.get("warehouseId").in(ctx.warehouseIds(VIEW)));
            if (visible.isEmpty()) return cb.disjunction();
            List<Predicate> all = new ArrayList<>();
            all.add(cb.or(visible.toArray(Predicate[]::new)));
            if (statusFilter != null) all.add(cb.equal(root.get("status"), statusFilter));
            if (warehouseId != null) all.add(cb.equal(root.get("warehouseId"), warehouseId));
            return cb.and(all.toArray(Predicate[]::new));
        };
        return adjustments.findAll(spec, Sort.by(Sort.Direction.DESC, "createdAt")).stream()
                .map(a -> new AdjustmentSummary(a.getId(), a.getNo(), a.getFactoryId(), a.getWarehouseId(), a.getReason(), a.getStatus().name(),
                        a.getCreatedBy(), a.getCreatedAt(), lineCount(a.getId()))).toList();
    }

    @Transactional(readOnly = true)
    AdjustmentResponse get(UUID id) {
        Adjustment a = load(id);
        require(a, VIEW);
        return toResponse(a);
    }

    // ------------------------------------------------------------ commands
    AdjustmentResponse create(AdjustmentRequest req) {
        UUID factoryId = catalog.factoryOfWarehouse(req.warehouseId()).orElseThrow(() -> new NotFoundException("Warehouse not found"));
        require(factoryId, req.warehouseId(), ADJUST);
        validate(factoryId, req);
        FactoryDirectory.FactoryRef ref = factories.find(factoryId).orElseThrow(() -> new NotFoundException("Factory not found"));
        Adjustment a = new Adjustment();
        a.setNo(numbering.next(factoryId, ref.code(), "ADJ", ZoneId.of(ref.timezone())));
        a.setFactoryId(factoryId);
        a.setWarehouseId(req.warehouseId());
        a.setReason(req.reason().trim());
        a = adjustments.saveAndFlush(a);
        insertLines(a.getId(), req.lines());
        audit.record("ADJUSTMENT_CREATED", "adjustment", a.getId(), factoryId, null, toResponse(a));
        return toResponse(a);
    }

    AdjustmentResponse update(UUID id, AdjustmentRequest req) {
        Adjustment a = load(id);
        require(a, ADJUST);
        requireCreator(a);
        requireStatus(a, AdjustmentStatus.DRAFT, "Only a draft can be edited");
        if (!req.warehouseId().equals(a.getWarehouseId())) {
            throw new BusinessRuleException("The warehouse of an adjustment cannot change");
        }
        validate(a.getFactoryId(), req);
        AdjustmentResponse before = toResponse(a);
        a.setReason(req.reason().trim());
        a = adjustments.saveAndFlush(a);
        jdbc.update("delete from inv.adjustment_line where adjustment_id = ?", id);
        insertLines(id, req.lines());
        audit.record("ADJUSTMENT_UPDATED", "adjustment", id, a.getFactoryId(), before, toResponse(a));
        return toResponse(a);
    }

    AdjustmentResponse submit(UUID id) {
        Adjustment a = load(id);
        require(a, ADJUST);
        requireCreator(a);
        requireStatus(a, AdjustmentStatus.DRAFT, "Only a draft can be submitted");
        List<AdjustmentLineResponse> adjLines = lines(id);
        validateLines(a, adjLines);
        a.setStatus(AdjustmentStatus.SUBMITTED);
        a.setSubmittedBy(currentStaff());
        a = adjustments.saveAndFlush(a);
        AdjustmentResponse res = toResponse(a);
        audit.record("ADJUSTMENT_SUBMITTED", "adjustment", id, a.getFactoryId(), null, res);
        BigDecimal qtyAbs = adjLines.stream()
                .map(l -> l.qtyDelta().abs())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        approvals.submit(new ApprovalSubmitCommand(
                "ADJUSTMENT", id, a.getNo(), a.getFactoryId(), a.getWarehouseId(),
                a.getSubmittedBy(), Map.of("qty_abs", qtyAbs, "line_count", adjLines.size()), null));
        return toResponse(load(id));
    }

    AdjustmentResponse approve(UUID id, String note) {
        Adjustment a = load(id);
        require(a, APPROVE);
        requireStatus(a, AdjustmentStatus.SUBMITTED, "Only a submitted adjustment can be approved");
        approvals.approveByDocument("ADJUSTMENT", id, note, "WEB", null);
        return toResponse(load(id));
    }

    AdjustmentResponse reject(UUID id, String note) {
        Adjustment a = load(id);
        require(a, APPROVE);
        requireStatus(a, AdjustmentStatus.SUBMITTED, "Only a submitted adjustment can be rejected");
        approvals.rejectByDocument("ADJUSTMENT", id, note, "WEB", null);
        return toResponse(load(id));
    }

    AdjustmentResponse cancel(UUID id) {
        Adjustment a = load(id);
        require(a, ADJUST);
        requireCreator(a);
        if (a.getStatus() != AdjustmentStatus.DRAFT && a.getStatus() != AdjustmentStatus.SUBMITTED) {
            throw new ConflictException("Only a draft or submitted adjustment can be cancelled");
        }
        if (a.getStatus() == AdjustmentStatus.SUBMITTED) {
            approvals.cancelByDocumentIfPending("ADJUSTMENT", id, "Cancelled by creator");
        }
        completeCancellation(id);
        return toResponse(load(id));
    }

    void completeApproval(UUID id, UUID decidedBy, String note) {
        Adjustment a = load(id);
        requireStatus(a, AdjustmentStatus.SUBMITTED, "Only a submitted adjustment can be approved");
        List<AdjustmentLineResponse> lines = new ArrayList<>(lines(id));
        lines.sort(postingOrder()); // one global lock order, so two approvals touching the same stock can never deadlock
        for (AdjustmentLineResponse l : lines) {
            try {
                posting.post(command(a.getFactoryId(), a.getWarehouseId(), id, l));
            } catch (BusinessRuleException e) {
                throw new BusinessRuleException("Line " + l.lineNo() + ": " + e.getMessage());
            }
        }
        a.setStatus(AdjustmentStatus.POSTED);
        a.setApprovedBy(decidedBy);
        a.setDecidedAt(Instant.now(clock));
        a.setDecisionNote(note);
        a = adjustments.saveAndFlush(a);
        AdjustmentResponse res = toResponse(a);
        audit.record("ADJUSTMENT_APPROVED", "adjustment", id, a.getFactoryId(), null, res);
        audit.record("ADJUSTMENT_POSTED", "adjustment", id, a.getFactoryId(), null, res);
    }

    void completeRejection(UUID id, UUID decidedBy, String reason) {
        Adjustment a = load(id);
        requireStatus(a, AdjustmentStatus.SUBMITTED, "Only a submitted adjustment can be rejected");
        a.setStatus(AdjustmentStatus.REJECTED);
        a.setApprovedBy(decidedBy);
        a.setDecidedAt(Instant.now(clock));
        a.setDecisionNote(reason);
        a = adjustments.saveAndFlush(a);
        audit.record("ADJUSTMENT_REJECTED", "adjustment", id, a.getFactoryId(), null, toResponse(a));
    }

    void completeCancellation(UUID id) {
        Adjustment a = load(id);
        if (a.getStatus() == AdjustmentStatus.CANCELLED) {
            return;
        }
        if (a.getStatus() != AdjustmentStatus.DRAFT && a.getStatus() != AdjustmentStatus.SUBMITTED) {
            throw new ConflictException("Only a draft or submitted adjustment can be cancelled");
        }
        a.setStatus(AdjustmentStatus.CANCELLED);
        a = adjustments.saveAndFlush(a);
        audit.record("ADJUSTMENT_CANCELLED", "adjustment", id, a.getFactoryId(), null, toResponse(a));
    }

    // ------------------------------------------------------------ rules
    /** Out-of-scope warehouse ⇒ 404; visible but missing the permission ⇒ 403. */
    private void require(UUID factoryId, UUID warehouseId, String permission) {
        ScopeContext ctx = scope.current();
        if (!ctx.canWarehouse(VIEW, factoryId, warehouseId)) {
            throw new NotFoundException("Warehouse not found");
        }
        if (!ctx.canWarehouse(permission, factoryId, warehouseId)) {
            throw new AccessDeniedException("Missing " + permission + " for this warehouse");
        }
    }

    private void require(Adjustment a, String permission) {
        if (!scope.current().canWarehouse(VIEW, a.getFactoryId(), a.getWarehouseId())) {
            throw new NotFoundException("Adjustment not found");
        }
        require(a.getFactoryId(), a.getWarehouseId(), permission);
    }

    private void requireCreator(Adjustment a) {
        if (!currentStaff().equals(a.getCreatedBy())) {
            throw new AccessDeniedException("Only the person who created the adjustment can do this");
        }
    }

    private static void requireStatus(Adjustment a, AdjustmentStatus expected, String message) {
        if (a.getStatus() != expected) {
            throw new ConflictException(message + " (current status: " + a.getStatus() + ")");
        }
    }

    /** Same item, tracking, unit and location rules the posting applies, checked when the document is saved. */
    private void validate(UUID factoryId, AdjustmentRequest req) {
        int no = 1;
        for (AdjustmentLineRequest l : req.lines()) {
            List<String> serials = l.serials() == null ? List.of() : l.serials().stream().map(s -> s == null ? "" : s.trim()).toList();
            AdjustmentLineResponse line = new AdjustmentLineResponse(no++, l.itemId(), "", l.binId(), blankToNull(l.lotNo()), l.lotId(), l.manufacturedAt(), l.expiresAt(),
                    l.qtyDelta(), l.uom().toUpperCase(), (l.inventoryClass() == null ? InventoryClass.RAW : l.inventoryClass()).name(), serials);
            checkLine(factoryId, req.warehouseId(), line);
        }
    }

    private void validateLines(Adjustment a, List<AdjustmentLineResponse> lines) {
        lines.forEach(l -> checkLine(a.getFactoryId(), a.getWarehouseId(), l));
    }

    private void checkLine(UUID factoryId, UUID warehouseId, AdjustmentLineResponse l) {
        try {
            posting.validate(command(factoryId, warehouseId, UUID.randomUUID(), l));
        } catch (BusinessRuleException e) {
            throw new BusinessRuleException("Line " + l.lineNo() + ": " + e.getMessage());
        }
    }

    private static PostingCommand command(UUID factoryId, UUID warehouseId, UUID docId, AdjustmentLineResponse l) {
        return new PostingCommand(factoryId, warehouseId, l.binId(), l.itemId(), InventoryClass.valueOf(l.inventoryClass()),
                l.qtyDelta().signum() > 0 ? MovementKind.ADJUST_IN : MovementKind.ADJUST_OUT, l.qtyDelta(), l.uom(),
                l.lotNo() == null && l.lotId() == null ? null : new LotSpec(l.lotNo(), l.lotId(), l.manufacturedAt(), l.expiresAt()),
                l.serials().isEmpty() ? null : l.serials(), "ADJUSTMENT", docId, String.valueOf(l.lineNo()), null, docId);
    }

    /** Global, deterministic order of balance keys (item, bin, lot, class) with the line number as the final tie-break. */
    static java.util.Comparator<AdjustmentLineResponse> postingOrder() {
        java.util.Comparator<String> nullsFirst = java.util.Comparator.nullsFirst(java.util.Comparator.<String>naturalOrder());
        java.util.Comparator<UUID> nullFirstId = java.util.Comparator.nullsFirst(java.util.Comparator.<UUID>naturalOrder());
        return java.util.Comparator.comparing(AdjustmentLineResponse::itemId)
                .thenComparing(AdjustmentLineResponse::binId, nullFirstId)
                .thenComparing(AdjustmentLineResponse::lotNo, nullsFirst)
                .thenComparing(AdjustmentLineResponse::lotId, nullFirstId)
                .thenComparing(AdjustmentLineResponse::inventoryClass)
                .thenComparingInt(AdjustmentLineResponse::lineNo);
    }

    // ------------------------------------------------------------ persistence helpers
    private Adjustment load(UUID id) {
        return adjustments.findById(id).orElseThrow(() -> new NotFoundException("Adjustment not found"));
    }

    private void insertLines(UUID adjustmentId, List<AdjustmentLineRequest> lines) {
        int no = 1;
        for (AdjustmentLineRequest l : lines) {
            List<String> serials = l.serials() == null ? List.of() : l.serials().stream().map(s -> s == null ? "" : s.trim()).toList();
            jdbc.update("""
                    insert into inv.adjustment_line(id, adjustment_id, line_no, item_id, bin_id, lot_no, lot_id, manufactured_at, expires_at,
                        qty_delta, uom, inventory_class, serials)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                    UUID.randomUUID(), adjustmentId, no++, l.itemId(), l.binId(), blankToNull(l.lotNo()), l.lotId(),
                    l.manufacturedAt() == null ? null : Timestamp.from(l.manufacturedAt()), l.expiresAt() == null ? null : Timestamp.from(l.expiresAt()),
                    l.qtyDelta(), l.uom().toUpperCase(), (l.inventoryClass() == null ? InventoryClass.RAW : l.inventoryClass()).name(),
                    serials.isEmpty() ? null : serials.toArray(new String[0]));
        }
    }

    private int lineCount(UUID id) {
        return jdbc.queryForObject("select count(*) from inv.adjustment_line where adjustment_id = ?", Integer.class, id);
    }

    private List<AdjustmentLineResponse> lines(UUID id) {
        return jdbc.query("""
                select l.line_no, l.item_id, i.code item_code, l.bin_id, l.lot_no, l.lot_id, l.manufactured_at, l.expires_at, l.qty_delta, l.uom, l.inventory_class, l.serials
                  from inv.adjustment_line l join item.item i on i.id = l.item_id where l.adjustment_id = ? order by l.line_no""",
                (rs, n) -> {
                    java.sql.Array arr = rs.getArray("serials");
                    Timestamp made = rs.getTimestamp("manufactured_at"), exp = rs.getTimestamp("expires_at");
                    return new AdjustmentLineResponse(rs.getInt("line_no"), rs.getObject("item_id", UUID.class), rs.getString("item_code"),
                            rs.getObject("bin_id", UUID.class), rs.getString("lot_no"), rs.getObject("lot_id", UUID.class),
                            made == null ? null : made.toInstant(), exp == null ? null : exp.toInstant(), rs.getBigDecimal("qty_delta"), rs.getString("uom"),
                            rs.getString("inventory_class"), arr == null ? List.of() : Arrays.asList((String[]) arr.getArray()));
                }, id);
    }

    private AdjustmentResponse toResponse(Adjustment a) {
        return new AdjustmentResponse(a.getId(), a.getNo(), a.getFactoryId(), a.getWarehouseId(), a.getReason(), a.getStatus().name(), a.getCreatedBy(),
                a.getSubmittedBy(), a.getApprovedBy(), a.getDecidedAt(), a.getDecisionNote(), a.getVersion() == null ? 0 : a.getVersion(), lines(a.getId()));
    }

    private static UUID currentStaff() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof AuditablePrincipal p) {
            return p.auditId();
        }
        throw new AccessDeniedException("Not authenticated");
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static AdjustmentStatus parseStatus(String s) {
        try {
            return AdjustmentStatus.valueOf(s.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new BusinessRuleException("Invalid status: " + s);
        }
    }
}
