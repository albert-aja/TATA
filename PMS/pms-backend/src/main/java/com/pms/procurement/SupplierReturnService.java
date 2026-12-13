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
import com.pms.platform.events.ApprovalRequestedEvent;
import com.pms.platform.idempotency.Idempotency;
import com.pms.platform.numbering.NumberingService;
import com.pms.platform.scope.FactoryDirectory;
import com.pms.platform.scope.FactoryDirectory.FactoryRef;
import com.pms.platform.scope.ScopeCatalog;
import com.pms.platform.scope.ScopeContext;
import com.pms.platform.scope.ScopeGuard;
import com.pms.platform.web.BusinessRuleException;
import com.pms.platform.web.ConflictException;
import com.pms.platform.web.NotFoundException;
import com.pms.procurement.SupplierReturnDtos.SupplierReturnDecisionRequest;
import com.pms.procurement.SupplierReturnDtos.SupplierReturnLineRequest;
import com.pms.procurement.SupplierReturnDtos.SupplierReturnLineResponse;
import com.pms.procurement.SupplierReturnDtos.SupplierReturnPage;
import com.pms.procurement.SupplierReturnDtos.SupplierReturnReasonRequest;
import com.pms.procurement.SupplierReturnDtos.SupplierReturnRequest;
import com.pms.procurement.SupplierReturnDtos.SupplierReturnResponse;
import com.pms.procurement.SupplierReturnDtos.SupplierReturnSummary;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
class SupplierReturnService {

    private static final String VIEW = "PROC_VIEW", MANAGE = "PROC_MANAGE", APPROVE = "PROC_APPROVE", DISPATCH = "INV_RECEIVE";
    private static final int SCALE = 4;

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;
    private final SupplierQuery suppliers;
    private final ItemQuery items;
    private final UomService uoms;
    private final ScopeCatalog catalog;
    private final FactoryDirectory factories;
    private final NumberingService numbering;
    private final InventoryPostingService posting;
    private final ScopeGuard scope;
    private final AuditService audit;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    SupplierReturnService(JdbcTemplate jdbc, SupplierQuery suppliers, ItemQuery items, UomService uoms,
                          ScopeCatalog catalog, FactoryDirectory factories, NumberingService numbering,
                          InventoryPostingService posting, ScopeGuard scope, AuditService audit,
                          ApplicationEventPublisher events, Clock clock) {
        this.jdbc = jdbc;
        this.named = new NamedParameterJdbcTemplate(jdbc);
        this.suppliers = suppliers;
        this.items = items;
        this.uoms = uoms;
        this.catalog = catalog;
        this.factories = factories;
        this.numbering = numbering;
        this.posting = posting;
        this.scope = scope;
        this.audit = audit;
        this.events = events;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    SupplierReturnPage<SupplierReturnSummary> list(UUID factoryId, UUID warehouseId, UUID supplierId,
                                                   String status, UUID ncrId, int page, int size) {
        ScopeContext ctx = scope.current();
        Set<UUID> visibleFactories = ctx.factoryIds(VIEW);
        Set<UUID> visibleWarehouses = ctx.warehouseIds(VIEW);
        if (visibleFactories.isEmpty() && visibleWarehouses.isEmpty()) {
            return new SupplierReturnPage<>(List.of(), 0L);
        }
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(size, 200));

        StringBuilder where = new StringBuilder(" where (");
        MapSqlParameterSource params = new MapSqlParameterSource();
        List<String> visClauses = new ArrayList<>();
        if (!visibleFactories.isEmpty()) {
            visClauses.add("r.factory_id in (:visFactories)");
            params.addValue("visFactories", visibleFactories);
        }
        if (!visibleWarehouses.isEmpty()) {
            visClauses.add("r.warehouse_id in (:visWarehouses)");
            params.addValue("visWarehouses", visibleWarehouses);
        }
        where.append(String.join(" or ", visClauses)).append(")");

        if (factoryId != null) {
            where.append(" and r.factory_id = :factoryId");
            params.addValue("factoryId", factoryId);
        }
        if (warehouseId != null) {
            where.append(" and r.warehouse_id = :warehouseId");
            params.addValue("warehouseId", warehouseId);
        }
        if (supplierId != null) {
            where.append(" and r.supplier_id = :supplierId");
            params.addValue("supplierId", supplierId);
        }
        if (status != null && !status.isBlank()) {
            where.append(" and r.status = :status");
            params.addValue("status", status.trim().toUpperCase(Locale.ROOT));
        }
        if (ncrId != null) {
            where.append(" and r.ncr_id = :ncrId");
            params.addValue("ncrId", ncrId);
        }

        Long total = named.queryForObject("select count(*) from proc.supplier_return r" + where, params, Long.class);
        params.addValue("limit", safeSize);
        params.addValue("offset", safePage * safeSize);

        List<SupplierReturnSummary> rows = named.query("""
                select r.id, r.no, r.factory_id, r.warehouse_id, r.supplier_id, r.ncr_id, r.status, r.reason_code, r.created_at,
                       (select count(*) from proc.supplier_return_line l where l.return_id = r.id) as line_count
                  from proc.supplier_return r""" + where + " order by r.created_at desc, r.no desc limit :limit offset :offset",
                params,
                (rs, n) -> {
                    UUID supId = rs.getObject("supplier_id", UUID.class);
                    return new SupplierReturnSummary(
                            rs.getObject("id", UUID.class), rs.getString("no"),
                            rs.getObject("factory_id", UUID.class), rs.getObject("warehouse_id", UUID.class),
                            supId, supplierCode(supId), rs.getObject("ncr_id", UUID.class),
                            rs.getString("status"), rs.getString("reason_code"),
                            rs.getInt("line_count"), rs.getTimestamp("created_at").toInstant());
                });
        return new SupplierReturnPage<>(rows, total == null ? 0L : total);
    }

    @Transactional(readOnly = true)
    SupplierReturnResponse get(UUID id) {
        ReturnHeader h = loadHeader(id);
        requireVisible(h);
        return toResponse(h);
    }

    SupplierReturnResponse create(SupplierReturnRequest req, UUID commandId) {
        UUID factoryId = catalog.factoryOfWarehouse(req.warehouseId())
                .orElseThrow(() -> new NotFoundException("Warehouse not found"));
        requireFactoryPerm(factoryId, req.warehouseId(), MANAGE);
        if (commandId != null) {
            Idempotency.lock(jdbc, "srt-create", commandId);
            List<ReturnHeader> existing = jdbc.query(selectHeaderSql() + " where command_id = ?", (rs, n) -> mapHeader(rs), commandId);
            if (!existing.isEmpty()) {
                ReturnHeader e = existing.get(0);
                if (!Objects.equals(currentStaff(), e.createdBy())
                        || !e.warehouseId().equals(req.warehouseId())
                        || !e.supplierId().equals(req.supplierId())) {
                    throw new ConflictException("This Idempotency-Key was already used for a different supplier return");
                }
                return toResponse(e).asDuplicate();
            }
        }

        checkSupplier(req.supplierId());
        validateReferences(factoryId, req);
        List<Line> lines = parseLines(req.lines());
        validateLines(factoryId, req.warehouseId(), req.goodsReceiptId(), lines);

        FactoryRef factory = factories.find(factoryId).orElseThrow(() -> new NotFoundException("Factory not found"));
        String no = numbering.next(factory.id(), factory.code(), "SRT", ZoneId.of(factory.timezone()));
        UUID id = UUID.randomUUID();
        UUID me = currentStaff();
        jdbc.update("""
                insert into proc.supplier_return(id, created_by, updated_by, no, factory_id, warehouse_id, supplier_id,
                    goods_receipt_id, po_id, ncr_id, status, reason_code, note, command_id)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'DRAFT', ?, ?, ?)""",
                id, me, me, no, factoryId, req.warehouseId(), req.supplierId(),
                req.goodsReceiptId(), req.poId(), req.ncrId(),
                req.reasonCode().trim().toUpperCase(Locale.ROOT), SupplierService.blankToNull(req.note()), commandId);
        insertLines(id, lines);

        SupplierReturnResponse res = toResponse(loadHeader(id));
        audit.record("SUPPLIER_RETURN_CREATED", "supplier_return", id, factoryId, null, res);
        return res;
    }

    SupplierReturnResponse update(UUID id, SupplierReturnRequest req) {
        ReturnHeader h = lockHeader(id);
        requireVisible(h);
        requireFactoryPerm(h.factoryId(), h.warehouseId(), MANAGE);
        requireCreator(h);
        requireStatus(h, "DRAFT", "Only a DRAFT supplier return can be edited");
        if (!req.warehouseId().equals(h.warehouseId())) {
            throw new BusinessRuleException("Warehouse of a supplier return cannot change");
        }
        checkSupplier(req.supplierId());
        validateReferences(h.factoryId(), req);
        List<Line> lines = parseLines(req.lines());
        validateLines(h.factoryId(), h.warehouseId(), req.goodsReceiptId(), lines);

        SupplierReturnResponse before = toResponse(h);
        UUID me = currentStaff();
        jdbc.update("""
                update proc.supplier_return
                   set supplier_id = ?, goods_receipt_id = ?, po_id = ?, ncr_id = ?, reason_code = ?, note = ?,
                       updated_by = ?, updated_at = now(), version = version + 1
                 where id = ?""",
                req.supplierId(), req.goodsReceiptId(), req.poId(), req.ncrId(),
                req.reasonCode().trim().toUpperCase(Locale.ROOT), SupplierService.blankToNull(req.note()), me, id);
        jdbc.update("delete from proc.supplier_return_line where return_id = ?", id);
        insertLines(id, lines);

        SupplierReturnResponse after = toResponse(loadHeader(id));
        audit.record("SUPPLIER_RETURN_UPDATED", "supplier_return", id, h.factoryId(), before, after);
        return after;
    }

    SupplierReturnResponse submit(UUID id) {
        ReturnHeader h = lockHeader(id);
        requireVisible(h);
        requireFactoryPerm(h.factoryId(), h.warehouseId(), MANAGE);
        requireCreator(h);
        requireStatus(h, "DRAFT", "Only a DRAFT supplier return can be submitted");
        List<Line> lines = storedLines(id);
        validateLines(h.factoryId(), h.warehouseId(), h.goodsReceiptId(), lines);

        UUID me = currentStaff();
        jdbc.update("""
                update proc.supplier_return
                   set status = 'SUBMITTED', submitted_by = ?, updated_by = ?, updated_at = now(), version = version + 1
                 where id = ?""", me, me, id);
        events.publishEvent(new ApprovalRequestedEvent("SUPPLIER_RETURN", id, h.no(), h.factoryId(), APPROVE, me));
        SupplierReturnResponse after = toResponse(loadHeader(id));
        audit.record("SUPPLIER_RETURN_SUBMITTED", "supplier_return", id, h.factoryId(), Map.of("status", h.status()), after);
        return after;
    }

    SupplierReturnResponse approve(UUID id, SupplierReturnDecisionRequest req) {
        ReturnHeader h = lockHeader(id);
        requireVisible(h);
        requireFactoryPerm(h.factoryId(), h.warehouseId(), APPROVE);
        requireStatus(h, "SUBMITTED", "Only a SUBMITTED supplier return can be approved");
        UUID me = currentStaff();
        SupplierReturnValidation.requireDifferentActor(h.submittedBy(), me, "approve");

        String note = req == null ? null : SupplierService.blankToNull(req.note());
        Instant now = clock.instant();
        jdbc.update("""
                update proc.supplier_return
                   set status = 'APPROVED', approved_by = ?, decided_at = ?, decision_note = ?,
                       updated_by = ?, updated_at = now(), version = version + 1
                 where id = ?""", me, Timestamp.from(now), note, me, id);
        SupplierReturnResponse after = toResponse(loadHeader(id));
        audit.record("SUPPLIER_RETURN_APPROVED", "supplier_return", id, h.factoryId(), Map.of("status", h.status()), after);
        return after;
    }

    SupplierReturnResponse reject(UUID id, SupplierReturnReasonRequest req) {
        ReturnHeader h = lockHeader(id);
        requireVisible(h);
        requireFactoryPerm(h.factoryId(), h.warehouseId(), APPROVE);
        requireStatus(h, "SUBMITTED", "Only a SUBMITTED supplier return can be rejected");
        UUID me = currentStaff();
        SupplierReturnValidation.requireDifferentActor(h.submittedBy(), me, "reject");

        Instant now = clock.instant();
        jdbc.update("""
                update proc.supplier_return
                   set status = 'DRAFT', approved_by = ?, decided_at = ?, decision_note = ?,
                       updated_by = ?, updated_at = now(), version = version + 1
                 where id = ?""", me, Timestamp.from(now), req.reason().trim(), me, id);
        SupplierReturnResponse after = toResponse(loadHeader(id));
        audit.record("SUPPLIER_RETURN_REJECTED", "supplier_return", id, h.factoryId(),
                Map.of("status", h.status()), Map.of("status", "DRAFT", "reason", req.reason().trim()));
        return after;
    }

    SupplierReturnResponse cancel(UUID id, SupplierReturnReasonRequest req) {
        ReturnHeader h = lockHeader(id);
        requireVisible(h);
        requireFactoryPerm(h.factoryId(), h.warehouseId(), MANAGE);
        if (!"DRAFT".equals(h.status()) && !"SUBMITTED".equals(h.status())) {
            throw new ConflictException("Only DRAFT or SUBMITTED supplier returns can be cancelled (current: " + h.status() + ")");
        }
        UUID me = currentStaff();
        jdbc.update("""
                update proc.supplier_return
                   set status = 'CANCELLED', decision_note = ?, updated_by = ?, updated_at = now(), version = version + 1
                 where id = ?""", req.reason().trim(), me, id);
        SupplierReturnResponse after = toResponse(loadHeader(id));
        audit.record("SUPPLIER_RETURN_CANCELLED", "supplier_return", id, h.factoryId(),
                Map.of("status", h.status()), Map.of("status", "CANCELLED", "reason", req.reason().trim()));
        return after;
    }

    SupplierReturnResponse dispatch(UUID id, UUID commandId) {
        Idempotency.lock(jdbc, "srt-dispatch", commandId);
        List<ReturnHeader> already = jdbc.query(selectHeaderSql() + " where dispatch_command_id = ?", (rs, n) -> mapHeader(rs), commandId);
        if (!already.isEmpty()) {
            ReturnHeader prev = already.get(0);
            if (!prev.id().equals(id) || !Objects.equals(currentStaff(), prev.dispatchedBy())) {
                throw new ConflictException("IDEMPOTENCY_KEY_REUSED",
                        "This Idempotency-Key was already used for a different supplier return dispatch");
            }
            requireVisible(prev);
            return toResponse(prev).asDuplicate();
        }

        ReturnHeader h = lockHeader(id);
        requireVisible(h);
        if (!scope.current().canWarehouse(DISPATCH, h.factoryId(), h.warehouseId())) {
            throw new AccessDeniedException("Missing " + DISPATCH + " for this warehouse");
        }
        requireStatus(h, "APPROVED", "Only an APPROVED supplier return can be dispatched");
        checkSupplier(h.supplierId());

        List<Line> lines = new ArrayList<>(storedLines(id));
        lines.sort(postingOrder());
        for (Line l : lines) {
            if ("CREDIT_ONLY".equals(l.disposition())) {
                continue;
            }
            try {
                PostingResult pr = posting.post(command(h.factoryId(), h.warehouseId(), id, l));
                jdbc.update("update proc.supplier_return_line set ledger_id = ?, lot_id = coalesce(lot_id, ?) where id = ?",
                        pr.ledgerId(), pr.lotId(), l.id());
            } catch (BusinessRuleException e) {
                throw new BusinessRuleException("Line " + l.lineNo() + ": " + e.getMessage());
            }
        }

        UUID me = currentStaff();
        Instant now = clock.instant();
        jdbc.update("""
                update proc.supplier_return
                   set status = 'DISPATCHED', dispatched_by = ?, dispatched_at = ?, dispatch_command_id = ?,
                       updated_by = ?, updated_at = now(), version = version + 1
                 where id = ?""", me, Timestamp.from(now), commandId, me, id);
        SupplierReturnResponse after = toResponse(loadHeader(id));
        audit.record("SUPPLIER_RETURN_DISPATCHED", "supplier_return", id, h.factoryId(), Map.of("status", h.status()), after);
        return after;
    }

    SupplierReturnResponse close(UUID id) {
        ReturnHeader h = lockHeader(id);
        requireVisible(h);
        requireFactoryPerm(h.factoryId(), h.warehouseId(), MANAGE);
        requireStatus(h, "DISPATCHED", "Only a DISPATCHED supplier return can be closed");
        UUID me = currentStaff();
        Instant now = clock.instant();
        jdbc.update("""
                update proc.supplier_return
                   set status = 'CLOSED', closed_by = ?, closed_at = ?, updated_by = ?, updated_at = now(), version = version + 1
                 where id = ?""", me, Timestamp.from(now), me, id);
        SupplierReturnResponse after = toResponse(loadHeader(id));
        audit.record("SUPPLIER_RETURN_CLOSED", "supplier_return", id, h.factoryId(), Map.of("status", h.status()), after);
        return after;
    }

    // ------------------------------------------------------------ Validation & Persistence Helpers
    private void validateReferences(UUID factoryId, SupplierReturnRequest req) {
        if (req.goodsReceiptId() != null) {
            List<Map<String, Object>> grn = jdbc.queryForList(
                    "select factory_id, supplier_id, status from proc.goods_receipt where id = ?", req.goodsReceiptId());
            if (grn.isEmpty()) {
                throw new BusinessRuleException("Goods receipt not found");
            }
            if (!factoryId.equals(grn.get(0).get("factory_id"))) {
                throw new BusinessRuleException("Goods receipt belongs to a different factory");
            }
            if (!req.supplierId().equals(grn.get(0).get("supplier_id"))) {
                throw new BusinessRuleException("Supplier does not match goods receipt");
            }
        }
        if (req.poId() != null) {
            List<Map<String, Object>> po = jdbc.queryForList(
                    "select factory_id, supplier_id from proc.purchase_order where id = ?", req.poId());
            if (po.isEmpty()) {
                throw new BusinessRuleException("Purchase order not found");
            }
            if (!factoryId.equals(po.get(0).get("factory_id"))) {
                throw new BusinessRuleException("Purchase order belongs to a different factory");
            }
            if (!req.supplierId().equals(po.get(0).get("supplier_id"))) {
                throw new BusinessRuleException("Supplier does not match purchase order");
            }
        }
    }

    private void validateLines(UUID factoryId, UUID warehouseId, UUID goodsReceiptId, List<Line> lines) {
        Set<String> seenSerials = new HashSet<>();
        for (Line l : lines) {
            try {
                if (l.receiptLineId() != null) {
                    List<Map<String, Object>> rl = jdbc.queryForList(
                            "select receipt_id, item_id from proc.goods_receipt_line where id = ?", l.receiptLineId());
                    if (rl.isEmpty()) {
                        throw new BusinessRuleException("Goods receipt line not found");
                    }
                    if (goodsReceiptId != null && !goodsReceiptId.equals(rl.get(0).get("receipt_id"))) {
                        throw new BusinessRuleException("Receipt line does not belong to the referenced goods receipt");
                    }
                    if (!l.itemId().equals(rl.get(0).get("item_id"))) {
                        throw new BusinessRuleException("Item does not match goods receipt line");
                    }
                }
                for (String sn : l.serials()) {
                    if (!seenSerials.add(l.itemId() + "|" + sn)) {
                        throw new BusinessRuleException("Serial number " + sn + " appears more than once on this return");
                    }
                }
                ItemInfo item = items.find(l.itemId()).orElseThrow(() -> new BusinessRuleException("Item not found"));
                uoms.convert(l.itemId(), l.qty(), l.uom(), item.baseUom(), SCALE);
                if (!"CREDIT_ONLY".equals(l.disposition())) {
                    posting.validate(command(factoryId, warehouseId, UUID.randomUUID(), l));
                }
            } catch (BusinessRuleException e) {
                throw new BusinessRuleException("Line " + l.lineNo() + ": " + e.getMessage());
            }
        }
    }

    private PostingCommand command(UUID factoryId, UUID warehouseId, UUID docId, Line l) {
        LotSpec lot = (l.lotId() != null || l.lotNo() != null)
                ? new LotSpec(l.lotNo(), l.lotId(), null, null) : null;
        return new PostingCommand(factoryId, warehouseId, l.binId(), l.itemId(), l.inventoryClass(),
                MovementKind.RETURN_TO_SUPPLIER, l.qty().negate(), l.uom(), lot,
                l.serials().isEmpty() ? null : l.serials(),
                "SUPPLIER_RETURN", docId, String.valueOf(l.lineNo()), null, docId);
    }

    private static List<Line> parseLines(List<SupplierReturnLineRequest> reqs) {
        List<Line> out = new ArrayList<>();
        int no = 1;
        for (SupplierReturnLineRequest r : reqs) {
            InventoryClass cls = SupplierReturnValidation.normalizeInventoryClass(r.inventoryClass());
            String disposition = SupplierReturnValidation.normalizeDisposition(r.disposition());
            List<String> serials = r.serials() == null ? List.of()
                    : r.serials().stream().map(s -> s == null ? "" : s.trim()).toList();
            out.add(new Line(null, no++, r.receiptLineId(), r.itemId(), r.binId(), r.lotId(),
                    SupplierService.blankToNull(r.lotNo()), r.qty(), r.uom().trim().toUpperCase(Locale.ROOT),
                    cls, disposition, null, serials));
        }
        return out;
    }

    private void insertLines(UUID returnId, List<Line> lines) {
        for (Line l : lines) {
            UUID lineId = UUID.randomUUID();
            jdbc.update("""
                    insert into proc.supplier_return_line(id, return_id, line_no, receipt_line_id, item_id, bin_id,
                        lot_id, lot_no, qty, uom, inventory_class, disposition)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                    lineId, returnId, l.lineNo(), l.receiptLineId(), l.itemId(), l.binId(),
                    l.lotId(), l.lotNo(), l.qty(), l.uom(), l.inventoryClass().name(), l.disposition());
            for (String sn : l.serials()) {
                jdbc.update("insert into proc.supplier_return_serial(return_line_id, serial_no) values (?, ?)", lineId, sn);
            }
        }
    }

    private List<Line> storedLines(UUID returnId) {
        return jdbc.query("""
                select id, line_no, receipt_line_id, item_id, bin_id, lot_id, lot_no, qty, uom,
                       inventory_class, disposition, ledger_id
                  from proc.supplier_return_line where return_id = ? order by line_no""",
                (rs, n) -> {
                    UUID lineId = rs.getObject("id", UUID.class);
                    List<String> serials = jdbc.queryForList(
                            "select serial_no from proc.supplier_return_serial where return_line_id = ? order by serial_no",
                            String.class, lineId);
                    return new Line(lineId, rs.getInt("line_no"), rs.getObject("receipt_line_id", UUID.class),
                            rs.getObject("item_id", UUID.class), rs.getObject("bin_id", UUID.class),
                            rs.getObject("lot_id", UUID.class), rs.getString("lot_no"),
                            rs.getBigDecimal("qty"), rs.getString("uom"),
                            InventoryClass.valueOf(rs.getString("inventory_class")),
                            rs.getString("disposition"), rs.getObject("ledger_id", UUID.class), serials);
                }, returnId);
    }

    private SupplierReturnResponse toResponse(ReturnHeader h) {
        List<SupplierReturnLineResponse> lines = new ArrayList<>();
        for (Line l : storedLines(h.id())) {
            ItemInfo item = items.find(l.itemId()).orElse(null);
            lines.add(new SupplierReturnLineResponse(
                    l.id(), l.lineNo(), l.receiptLineId(), l.itemId(),
                    item == null ? "?" : item.code(), item == null ? "?" : item.name(),
                    l.binId(), l.lotId(), l.lotNo(), l.qty(), l.uom(),
                    l.inventoryClass().name(), l.disposition(), l.ledgerId(), l.serials()));
        }
        return new SupplierReturnResponse(
                h.id(), h.no(), h.factoryId(), h.warehouseId(), h.supplierId(), supplierCode(h.supplierId()),
                h.goodsReceiptId(), h.poId(), h.ncrId(), h.status(), h.reasonCode(), h.note(),
                h.createdBy(), h.submittedBy(), h.approvedBy(), h.decidedAt(), h.decisionNote(),
                h.dispatchedBy(), h.dispatchedAt(), h.closedBy(), h.closedAt(), h.createdAt(), false, lines);
    }

    private void checkSupplier(UUID supplierId) {
        SupplierQuery.SupplierInfo s = suppliers.find(supplierId)
                .orElseThrow(() -> new BusinessRuleException("Supplier not found"));
        if (!s.active()) {
            throw new BusinessRuleException("Supplier " + s.code() + " is inactive");
        }
    }

    private String supplierCode(UUID supplierId) {
        return suppliers.find(supplierId).map(SupplierQuery.SupplierInfo::code).orElse("?");
    }

    private ReturnHeader loadHeader(UUID id) {
        List<ReturnHeader> rows = jdbc.query(selectHeaderSql() + " where id = ?", (rs, n) -> mapHeader(rs), id);
        if (rows.isEmpty()) {
            throw new NotFoundException("Supplier return not found");
        }
        return rows.get(0);
    }

    private ReturnHeader lockHeader(UUID id) {
        List<ReturnHeader> rows = jdbc.query(selectHeaderSql() + " where id = ? for update", (rs, n) -> mapHeader(rs), id);
        if (rows.isEmpty()) {
            throw new NotFoundException("Supplier return not found");
        }
        return rows.get(0);
    }

    private static String selectHeaderSql() {
        return """
                select id, no, factory_id, warehouse_id, supplier_id, goods_receipt_id, po_id, ncr_id, status,
                       reason_code, note, created_by, submitted_by, approved_by, decided_at, decision_note,
                       dispatched_by, dispatched_at, closed_by, closed_at, created_at
                  from proc.supplier_return""";
    }

    private void requireVisible(ReturnHeader h) {
        if (!scope.current().canWarehouse(VIEW, h.factoryId(), h.warehouseId())) {
            throw new NotFoundException("Supplier return not found");
        }
    }

    private void requireFactoryPerm(UUID factoryId, UUID warehouseId, String perm) {
        ScopeContext ctx = scope.current();
        if (!ctx.canWarehouse(VIEW, factoryId, warehouseId)) {
            throw new NotFoundException("Warehouse not found");
        }
        if (!ctx.can(perm, factoryId)) {
            throw new AccessDeniedException("Missing " + perm + " for this factory");
        }
    }

    private static void requireCreator(ReturnHeader h) {
        if (!Objects.equals(currentStaff(), h.createdBy())) {
            throw new AccessDeniedException("Only the creator of the supplier return can do this");
        }
    }

    private static void requireStatus(ReturnHeader h, String expected, String msg) {
        if (!expected.equals(h.status())) {
            throw new ConflictException(msg + " (current status: " + h.status() + ")");
        }
    }

    private static Comparator<Line> postingOrder() {
        Comparator<UUID> idOrder = Comparator.nullsFirst(Comparator.<UUID>naturalOrder());
        return Comparator.comparing(Line::itemId).thenComparing(Line::binId, idOrder)
                .thenComparing(Line::lotNo, Comparator.nullsFirst(Comparator.<String>naturalOrder()))
                .thenComparing(l -> l.inventoryClass().name()).thenComparingInt(Line::lineNo);
    }

    private static ReturnHeader mapHeader(ResultSet rs) throws SQLException {
        return new ReturnHeader(
                rs.getObject("id", UUID.class), rs.getString("no"),
                rs.getObject("factory_id", UUID.class), rs.getObject("warehouse_id", UUID.class),
                rs.getObject("supplier_id", UUID.class), rs.getObject("goods_receipt_id", UUID.class),
                rs.getObject("po_id", UUID.class), rs.getObject("ncr_id", UUID.class),
                rs.getString("status"), rs.getString("reason_code"), rs.getString("note"),
                rs.getObject("created_by", UUID.class), rs.getObject("submitted_by", UUID.class),
                rs.getObject("approved_by", UUID.class), instant(rs.getTimestamp("decided_at")),
                rs.getString("decision_note"), rs.getObject("dispatched_by", UUID.class),
                instant(rs.getTimestamp("dispatched_at")), rs.getObject("closed_by", UUID.class),
                instant(rs.getTimestamp("closed_at")), rs.getTimestamp("created_at").toInstant());
    }

    private static Instant instant(Timestamp t) {
        return t == null ? null : t.toInstant();
    }

    private static UUID currentStaff() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof AuditablePrincipal p) {
            return p.auditId();
        }
        throw new AccessDeniedException("Not authenticated");
    }

    private record ReturnHeader(UUID id, String no, UUID factoryId, UUID warehouseId, UUID supplierId,
                                UUID goodsReceiptId, UUID poId, UUID ncrId, String status, String reasonCode,
                                String note, UUID createdBy, UUID submittedBy, UUID approvedBy, Instant decidedAt,
                                String decisionNote, UUID dispatchedBy, Instant dispatchedAt,
                                UUID closedBy, Instant closedAt, Instant createdAt) { }

    private record Line(UUID id, int lineNo, UUID receiptLineId, UUID itemId, UUID binId, UUID lotId, String lotNo,
                        BigDecimal qty, String uom, InventoryClass inventoryClass, String disposition,
                        UUID ledgerId, List<String> serials) { }
}
