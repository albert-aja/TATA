package com.pms.inventory;

import com.pms.platform.audit.AuditService;
import com.pms.platform.audit.AuditablePrincipal;
import com.pms.platform.idempotency.Idempotency;
import com.pms.platform.idempotency.IdempotencyService;
import com.pms.platform.scope.LocationDirectory;
import com.pms.platform.scope.ScopeCatalog;
import com.pms.platform.scope.ScopeContext;
import com.pms.platform.scope.ScopeGuard;
import com.pms.platform.web.BusinessRuleException;
import com.pms.platform.web.ConflictException;
import com.pms.platform.web.NotFoundException;
import jakarta.persistence.criteria.Predicate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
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
class PalletService {

    static final String VIEW = "INV_VIEW", MANAGE = "INV_PALLET";
    static final UUID NIL = InventoryPostingService.NIL;

    private final PalletRepository pallets;
    private final JdbcTemplate jdbc;
    private final PalletCodeStrategy codeStrategy;
    private final ScopeCatalog catalog;
    private final LocationDirectory locations;
    private final ScopeGuard scope;
    private final AuditService audit;
    private final IdempotencyService idempotency;

    PalletService(PalletRepository pallets, JdbcTemplate jdbc, PalletCodeStrategy codeStrategy, ScopeCatalog catalog, LocationDirectory locations, ScopeGuard scope, AuditService audit, IdempotencyService idempotency) {
        this.pallets = pallets;
        this.jdbc = jdbc;
        this.codeStrategy = codeStrategy;
        this.catalog = catalog;
        this.locations = locations;
        this.scope = scope;
        this.audit = audit;
        this.idempotency = idempotency;
    }

    // ------------------------------------------------------------ queries
    @Transactional(readOnly = true)
    List<PalletSummary> list(UUID warehouseId, String status, String code, int limit) {
        ScopeContext ctx = scope.current();
        Specification<Pallet> spec = (root, q, cb) -> {
            List<Predicate> visible = new ArrayList<>();
            if (!ctx.factoryIds(VIEW).isEmpty()) visible.add(root.get("factoryId").in(ctx.factoryIds(VIEW)));
            if (!ctx.warehouseIds(VIEW).isEmpty()) visible.add(root.get("warehouseId").in(ctx.warehouseIds(VIEW)));
            if (visible.isEmpty()) return cb.disjunction();
            List<Predicate> all = new ArrayList<>();
            all.add(cb.or(visible.toArray(Predicate[]::new)));
            if (warehouseId != null) all.add(cb.equal(root.get("warehouseId"), warehouseId));
            if (status != null && !status.isBlank()) all.add(cb.equal(root.get("status"), status.toUpperCase()));
            if (code != null && !code.isBlank()) all.add(cb.like(root.get("code"), "%" + code.trim().replace("%", "") + "%"));
            return cb.and(all.toArray(Predicate[]::new));
        };
        return pallets.findAll(spec, PageRequest.of(0, Math.max(1, Math.min(limit, 500)), Sort.by(Sort.Direction.DESC, "createdAt"))).stream()
                .map(p -> new PalletSummary(p.getId(), p.getCode(), p.getFactoryId(), p.getWarehouseId(), p.getBinId(), p.getStatus(),
                        jdbc.queryForObject("select count(*) from inv.pallet_content where pallet_id = ?", Integer.class, p.getId()), p.getCreatedAt()))
                .toList();
    }

    @Transactional(readOnly = true)
    PalletResponse get(UUID id) {
        Pallet p = load(id);
        requireVisible(p);
        return toResponse(p);
    }

    // ------------------------------------------------------------ commands
    /** {@code commandId} is the client's Idempotency-Key (optional): a repeat returns the original pallet and creates nothing. */
    PalletResponse create(PalletRequest req, UUID commandId) {
        UUID factoryId = catalog.factoryOfWarehouse(req.warehouseId()).orElseThrow(() -> new NotFoundException("Warehouse not found"));
        require(factoryId, req.warehouseId(), MANAGE);
        if (commandId != null) {
            Idempotency.lock(jdbc, "pallet-create", commandId);
            var existing = pallets.findByCommandId(commandId);
            if (existing.isPresent()) {
                Pallet e = existing.get();
                if (!currentStaff().equals(e.getCreatedBy()) || !e.getWarehouseId().equals(req.warehouseId()) || !java.util.Objects.equals(e.getBinId(), req.binId())) {
                    throw new ConflictException("IDEMPOTENCY_KEY_REUSED", "This Idempotency-Key was already used for a different request");
                }
                idempotency.checkOrRecordFingerprint("pallet.create", commandId, req, "pallet", e.getId(), 201, toResponse(e));
                return toResponse(e).asDuplicate();
            }
        }
        if (req.binId() != null && !locations.warehouseOfBin(req.binId()).map(req.warehouseId()::equals).orElse(false)) {
            throw new BusinessRuleException("The bin does not belong to this warehouse");
        }
        Pallet p = new Pallet();
        p.setCode(codeStrategy.nextCode(factoryId));
        p.setFactoryId(factoryId);
        p.setWarehouseId(req.warehouseId());
        p.setBinId(req.binId());
        p.setCommandId(commandId);
        p = pallets.saveAndFlush(p);
        PalletResponse created = toResponse(p);
        idempotency.checkOrRecordFingerprint("pallet.create", commandId, req, "pallet", p.getId(), 201, created);
        audit.record("PALLET_CREATED", "pallet", p.getId(), factoryId, null, created);
        return created;
    }

    PalletResponse close(UUID id) {
        Pallet p = lock(id);
        require(p.getFactoryId(), p.getWarehouseId(), MANAGE);
        if (!"OPEN".equals(p.getStatus())) {
            throw new ConflictException("The pallet is already closed");
        }
        p.setStatus("CLOSED");
        p = pallets.saveAndFlush(p);
        audit.record("PALLET_CLOSED", "pallet", id, p.getFactoryId(), null, toResponse(p));
        return toResponse(p);
    }

    PalletResponse reopen(UUID id) {
        Pallet p = lock(id);
        require(p.getFactoryId(), p.getWarehouseId(), MANAGE);
        if (!"CLOSED".equals(p.getStatus())) {
            throw new ConflictException("The pallet is not closed");
        }
        if (hasOpenTask(id)) {
            throw new ConflictException("The pallet has an open putaway task");
        }
        p.setStatus("OPEN");
        p = pallets.saveAndFlush(p);
        audit.record("PALLET_REOPENED", "pallet", id, p.getFactoryId(), null, toResponse(p));
        return toResponse(p);
    }

    /** Logs a print request and returns the label payload. Optional Idempotency-Key: a repeat returns the same label without logging again. */
    LabelResponse printLabel(UUID id, LabelRequest req, UUID commandId) {
        Pallet p = lock(id);
        require(p.getFactoryId(), p.getWarehouseId(), MANAGE);
        int copies = req.copies() == null ? 1 : req.copies();
        String format = resolveLabelFormat(p.getCode(), req.format());
        if (commandId != null) {
            Idempotency.lock(jdbc, "pallet-label", commandId);
            var logged = jdbc.queryForList("select pallet_id, requested_by, copies, requested_at from inv.label_print_log where command_id = ?", commandId);
            if (!logged.isEmpty()) {
                var row = logged.get(0);
                if (!id.equals(row.get("pallet_id")) || !currentStaff().equals(row.get("requested_by")) || copies != (Integer) row.get("copies")) {
                    throw new ConflictException("This Idempotency-Key was already used for a different request");
                }
                return label(p, copies, format, ((java.sql.Timestamp) row.get("requested_at")).toInstant()).asDuplicate();
            }
        }
        java.time.Instant now = java.time.Instant.now();
        jdbc.update("insert into inv.label_print_log(id, pallet_id, requested_by, requested_at, copies, format, command_id) values (?, ?, ?, ?, ?, ?, ?)",
                UUID.randomUUID(), id, currentStaff(), java.sql.Timestamp.from(now), copies, format, commandId);
        p.setLabelPrintedAt(now);
        pallets.saveAndFlush(p);
        audit.record("PALLET_LABEL_PRINTED", "pallet", id, p.getFactoryId(), null, java.util.Map.of("copies", copies, "format", format));
        return label(p, copies, format, now);
    }

    static String resolveLabelFormat(String code, String requestedFormat) {
        boolean ssccCode = Sscc.isValid(code);
        if (requestedFormat == null || requestedFormat.isBlank()) {
            return ssccCode ? "SSCC" : "INTERNAL";
        }
        String fmt = requestedFormat.trim().toUpperCase(Locale.ROOT);
        if ("SSCC".equals(fmt) && !ssccCode) {
            throw new BusinessRuleException("SSCC label format requires an 18-digit SSCC pallet code");
        }
        return fmt;
    }

    private LabelResponse label(Pallet p, int copies, String format, java.time.Instant at) {
        List<LabelLine> lines = toResponse(p).contents().stream().map(c -> new LabelLine(c.itemCode(), c.itemName(), c.lotNo(), c.qty(), c.uom())).toList();
        String barcode = "SSCC".equals(format) ? "(00)" + p.getCode() : p.getCode();
        String human = "SSCC".equals(format) ? "(00) " + p.getCode() : p.getCode();
        return new LabelResponse(p.getCode(), barcode, human, copies, format, at, lines, false);
    }

    // ------------------------------------------------------------ shared with the other pallet services
    void save(Pallet p) {
        pallets.saveAndFlush(p);
    }

    boolean hasOpenTask(UUID palletId) {
        return jdbc.queryForObject("select count(*) from inv.putaway_task where pallet_id = ? and status = 'OPEN'", Integer.class, palletId) > 0;
    }

    Pallet load(UUID id) {
        return pallets.findById(id).orElseThrow(() -> new NotFoundException("Pallet not found"));
    }

    /** Locked load; out-of-scope pallets are 404 before anything else is revealed. */
    Pallet lock(UUID id) {
        Pallet p = pallets.lockById(id).orElseThrow(() -> new NotFoundException("Pallet not found"));
        requireVisible(p);
        return p;
    }

    void requireVisible(Pallet p) {
        if (!scope.current().canWarehouse(VIEW, p.getFactoryId(), p.getWarehouseId())) {
            throw new NotFoundException("Pallet not found");
        }
    }

    /** Out-of-scope warehouse ⇒ 404; visible but missing the permission ⇒ 403. */
    void require(UUID factoryId, UUID warehouseId, String permission) {
        ScopeContext ctx = scope.current();
        if (!ctx.canWarehouse(VIEW, factoryId, warehouseId)) {
            throw new NotFoundException("Warehouse not found");
        }
        if (!ctx.canWarehouse(permission, factoryId, warehouseId)) {
            throw new AccessDeniedException("Missing " + permission + " for this warehouse");
        }
    }

    PalletResponse toResponse(Pallet p) {
        List<PalletContentResponse> contents = jdbc.query("""
                select c.item_id, i.code, i.name, c.lot_id, lot.lot_no, c.inventory_class, c.qty, i.base_uom, c.serials
                  from inv.pallet_content c join item.item i on i.id = c.item_id left join inv.lot lot on lot.id = c.lot_id
                 where c.pallet_id = ? order by i.code, lot.lot_no nulls first, c.inventory_class""", (rs, n) -> {
            java.sql.Array arr = rs.getArray("serials");
            return new PalletContentResponse(rs.getObject("item_id", UUID.class), rs.getString("code"), rs.getString("name"), rs.getObject("lot_id", UUID.class), rs.getString("lot_no"),
                    rs.getString("inventory_class"), rs.getBigDecimal("qty"), rs.getString("base_uom"), arr == null ? List.of() : Arrays.asList((String[]) arr.getArray()));
        }, p.getId());
        return new PalletResponse(p.getId(), p.getCode(), p.getFactoryId(), p.getWarehouseId(), p.getBinId(), p.getStatus(), p.getLabelPrintedAt(), p.getCreatedBy(),
                p.getVersion() == null ? 0 : p.getVersion(), contents, consistent(p), false);
    }

    /** True when, for every stock key on this pallet, all pallets together hold no more than the balance at the pallet's bin. */
    boolean consistent(Pallet p) {
        UUID binKey = p.getBinId() == null ? NIL : p.getBinId();
        return jdbc.queryForObject("""
                select not exists (
                    select 1 from inv.pallet_content mine
                     where mine.pallet_id = ?
                       and (select coalesce(sum(c.qty), 0) from inv.pallet_content c join inv.pallet pl on pl.id = c.pallet_id
                             where pl.warehouse_id = ? and coalesce(pl.bin_id, ?::uuid) = ? and c.item_id = mine.item_id and c.lot_key = mine.lot_key and c.inventory_class = mine.inventory_class)
                         > coalesce((select b.qty_on_hand from inv.stock_balance b where b.warehouse_id = ? and b.bin_key = ? and b.item_id = mine.item_id
                                      and b.lot_key = mine.lot_key and b.inventory_class = mine.inventory_class), 0))""", Boolean.class,
                p.getId(), p.getWarehouseId(), NIL, binKey, p.getWarehouseId(), binKey);
    }

    static UUID currentStaff() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof AuditablePrincipal a) {
            return a.auditId();
        }
        throw new AccessDeniedException("Not authenticated");
    }
}
