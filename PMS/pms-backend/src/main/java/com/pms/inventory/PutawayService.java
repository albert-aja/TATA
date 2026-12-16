package com.pms.inventory;

import com.pms.platform.audit.AuditService;
import com.pms.platform.idempotency.Idempotency;
import com.pms.platform.idempotency.IdempotencyService;
import com.pms.platform.numbering.NumberingService;
import com.pms.platform.scope.FactoryDirectory;
import com.pms.platform.scope.LocationDirectory;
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
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
class PutawayService {

    private static final String VIEW = "INV_VIEW", PUTAWAY = "INV_PUTAWAY";
    private static final UUID NIL = InventoryPostingService.NIL;

    private final PutawayTaskRepository tasks;
    private final PalletService pallets;
    private final InventoryPostingService posting;
    private final JdbcTemplate jdbc;
    private final LocationDirectory locations;
    private final FactoryDirectory factories;
    private final NumberingService numbering;
    private final ScopeGuard scope;
    private final AuditService audit;
    private final Clock clock;
    private final IdempotencyService idempotency;

    PutawayService(PutawayTaskRepository tasks, PalletService pallets, InventoryPostingService posting, JdbcTemplate jdbc, LocationDirectory locations,
                   FactoryDirectory factories, NumberingService numbering, ScopeGuard scope, AuditService audit, Clock clock,
                   IdempotencyService idempotency) {
        this.tasks = tasks;
        this.pallets = pallets;
        this.posting = posting;
        this.jdbc = jdbc;
        this.locations = locations;
        this.factories = factories;
        this.numbering = numbering;
        this.scope = scope;
        this.audit = audit;
        this.clock = clock;
        this.idempotency = idempotency;
    }

    // ------------------------------------------------------------ queries
    @Transactional(readOnly = true)
    List<PutawaySummary> list(String status, UUID warehouseId, UUID palletId, int limit) {
        ScopeContext ctx = scope.current();
        Specification<PutawayTask> spec = (root, q, cb) -> {
            List<Predicate> visible = new ArrayList<>();
            if (!ctx.factoryIds(VIEW).isEmpty()) visible.add(root.get("factoryId").in(ctx.factoryIds(VIEW)));
            if (!ctx.warehouseIds(VIEW).isEmpty()) visible.add(root.get("warehouseId").in(ctx.warehouseIds(VIEW)));
            if (visible.isEmpty()) return cb.disjunction();
            List<Predicate> all = new ArrayList<>();
            all.add(cb.or(visible.toArray(Predicate[]::new)));
            if (status != null && !status.isBlank()) all.add(cb.equal(root.get("status"), status.toUpperCase()));
            if (warehouseId != null) all.add(cb.equal(root.get("warehouseId"), warehouseId));
            if (palletId != null) all.add(cb.equal(root.get("palletId"), palletId));
            return cb.and(all.toArray(Predicate[]::new));
        };
        return tasks.findAll(spec, PageRequest.of(0, Math.max(1, Math.min(limit, 500)), Sort.by(Sort.Direction.DESC, "createdAt"))).stream()
                .map(t -> new PutawaySummary(t.getId(), t.getNo(), t.getWarehouseId(), t.getPalletId(), palletCode(t.getPalletId()), t.getFromBinId(), t.getToBinId(), t.getStatus(), t.getCreatedAt()))
                .toList();
    }

    @Transactional(readOnly = true)
    PutawayResponse get(UUID id) {
        PutawayTask t = load(id);
        requireVisible(t);
        return toResponse(t);
    }

    // ------------------------------------------------------------ commands
    /** {@code commandId} is the client's Idempotency-Key (optional: creating a task moves no stock). */
    PutawayResponse create(PutawayRequest req, UUID commandId) {
        Pallet p = pallets.lock(req.palletId());
        pallets.require(p.getFactoryId(), p.getWarehouseId(), PUTAWAY);
        if (commandId != null) {
            Idempotency.lock(jdbc, "putaway-create", commandId);
            var existing = tasks.findByCommandId(commandId);
            if (existing.isPresent()) {
                PutawayTask e = existing.get();
                if (!PalletService.currentStaff().equals(e.getCreatedBy()) || !e.getPalletId().equals(req.palletId()) || !e.getToBinId().equals(req.toBinId())) {
                    throw new ConflictException("IDEMPOTENCY_KEY_REUSED", "This Idempotency-Key was already used for a different request");
                }
                idempotency.checkOrRecordFingerprint("putaway.create", commandId, req, "putaway_task", e.getId(), 201, toResponse(e));
                return toResponse(e).asDuplicate();
            }
        }
        if (jdbc.queryForObject("select count(*) from inv.pallet_content where pallet_id = ?", Integer.class, p.getId()) == 0) {
            throw new BusinessRuleException("The pallet is empty; there is nothing to put away");
        }
        if (!locations.warehouseOfBin(req.toBinId()).map(p.getWarehouseId()::equals).orElse(false)) {
            throw new BusinessRuleException("The target bin does not belong to the pallet's warehouse");
        }
        if (req.toBinId().equals(p.getBinId())) {
            throw new BusinessRuleException("The pallet is already in that bin");
        }
        if (pallets.hasOpenTask(p.getId())) {
            throw new ConflictException("The pallet already has an open putaway task");
        }
        FactoryDirectory.FactoryRef ref = factories.find(p.getFactoryId()).orElseThrow(() -> new NotFoundException("Factory not found"));
        PutawayTask t = new PutawayTask();
        t.setNo(numbering.next(ref.id(), ref.code(), "PUT", ZoneId.of(ref.timezone())));
        t.setFactoryId(p.getFactoryId());
        t.setWarehouseId(p.getWarehouseId());
        t.setPalletId(p.getId());
        t.setFromBinId(p.getBinId());
        t.setToBinId(req.toBinId());
        t.setCommandId(commandId);
        t = tasks.saveAndFlush(t);
        PutawayResponse created = toResponse(t);
        idempotency.checkOrRecordFingerprint("putaway.create", commandId, req, "putaway_task", t.getId(), 201, created);
        audit.record("PUTAWAY_CREATED", "putaway_task", t.getId(), t.getFactoryId(), null, created);
        return created;
    }

    PutawayResponse cancel(UUID id) {
        PutawayTask t = lock(id);
        pallets.require(t.getFactoryId(), t.getWarehouseId(), PUTAWAY);
        if (!"OPEN".equals(t.getStatus())) {
            throw new ConflictException("Only an open task can be cancelled (current status: " + t.getStatus() + ")");
        }
        t.setStatus("CANCELLED");
        t = tasks.saveAndFlush(t);
        audit.record("PUTAWAY_CANCELLED", "putaway_task", id, t.getFactoryId(), null, toResponse(t));
        return toResponse(t);
    }

    private record Content(UUID itemId, UUID lotId, String cls, BigDecimal qty, List<String> serials) { }

    /**
     * Moves the whole pallet: for every content line an OUT at the old bin and an IN at the new bin, all in this transaction.
     * Stock-changing, so the client's Idempotency-Key is mandatory; a repeat by the same person returns the finished task with {@code duplicate = true}.
     */
    PutawayResponse complete(UUID id, UUID commandId) {
        Idempotency.lock(jdbc, "putaway-complete", commandId);
        PutawayTask t = lock(id);
        pallets.require(t.getFactoryId(), t.getWarehouseId(), PUTAWAY);
        if ("DONE".equals(t.getStatus()) && commandId.equals(t.getDoneCommandId())) {
            if (!PalletService.currentStaff().equals(t.getDoneBy())) {
                throw new ConflictException("This Idempotency-Key was already used by someone else");
            }
            return toResponse(t).asDuplicate();
        }
        if (tasks.existsByDoneCommandIdAndIdNot(commandId, id)) {
            throw new ConflictException("This Idempotency-Key was already used for a different task");
        }
        if (!"OPEN".equals(t.getStatus())) {
            throw new ConflictException("The task is " + t.getStatus() + ", not open");
        }
        // One putaway completion at a time per warehouse: two pallets moving between the same bins can never deadlock each other.
        Idempotency.lock(jdbc, "putaway-warehouse", t.getWarehouseId());
        Pallet p = pallets.lock(t.getPalletId());
        if (!java.util.Objects.equals(p.getBinId(), t.getFromBinId())) {
            throw new ConflictException("The pallet is no longer in the bin this task was created for");
        }
        if (!pallets.consistent(p)) {
            throw new ConflictException("The pallet's contents no longer match the stock at its location; fix the contents before putting it away");
        }
        List<Content> contents = jdbc.query("""
                select c.item_id, c.lot_id, c.inventory_class, c.qty, c.serials from inv.pallet_content c where c.pallet_id = ?""", (rs, n) -> {
            java.sql.Array arr = rs.getArray("serials");
            return new Content(rs.getObject("item_id", UUID.class), rs.getObject("lot_id", UUID.class), rs.getString("inventory_class"), rs.getBigDecimal("qty"),
                    arr == null ? List.of() : Arrays.asList((String[]) arr.getArray()));
        }, p.getId());
        contents = new ArrayList<>(contents);
        contents.sort(Comparator.comparing((Content c) -> c.itemId()).thenComparing(c -> c.lotId() == null ? NIL : c.lotId()).thenComparing(Content::cls));

        int no = 1;
        for (Content c : contents) {
            LotSpec lot = c.lotId() == null ? null : new LotSpec(null, c.lotId(), null, null);
            List<String> serials = c.serials().isEmpty() ? null : c.serials();
            InventoryClass cls = InventoryClass.valueOf(c.cls());
            try {
                posting.post(new PostingCommand(t.getFactoryId(), t.getWarehouseId(), t.getFromBinId(), c.itemId(), cls, MovementKind.PUTAWAY, c.qty().negate(), null, lot, serials,
                        "PUTAWAY", t.getId(), no + "-out", null, t.getId()));
                posting.post(new PostingCommand(t.getFactoryId(), t.getWarehouseId(), t.getToBinId(), c.itemId(), cls, MovementKind.PUTAWAY, c.qty(), null, lot, serials,
                        "PUTAWAY", t.getId(), no + "-in", null, t.getId()));
            } catch (BusinessRuleException e) {
                throw new BusinessRuleException("Line " + no + ": " + e.getMessage());
            }
            no++;
        }
        p.setBinId(t.getToBinId());
        pallets.save(p);
        UUID by = PalletService.currentStaff();
        jdbc.update("insert into inv.pallet_movement(id, pallet_id, from_bin_id, to_bin_id, putaway_task_id, at, by, command_id) values (?, ?, ?, ?, ?, ?, ?, ?)",
                UUID.randomUUID(), p.getId(), t.getFromBinId(), t.getToBinId(), t.getId(), java.sql.Timestamp.from(Instant.now(clock)), by, commandId);
        t.setStatus("DONE");
        t.setDoneBy(by);
        t.setDoneAt(Instant.now(clock));
        t.setDoneCommandId(commandId);
        t = tasks.saveAndFlush(t);
        PutawayResponse res = toResponse(t);
        audit.record("PUTAWAY_DONE", "putaway_task", id, t.getFactoryId(), null, res);
        return res;
    }

    // ------------------------------------------------------------ helpers
    private PutawayTask load(UUID id) {
        return tasks.findById(id).orElseThrow(() -> new NotFoundException("Putaway task not found"));
    }

    private PutawayTask lock(UUID id) {
        PutawayTask t = tasks.lockById(id).orElseThrow(() -> new NotFoundException("Putaway task not found"));
        requireVisible(t);
        return t;
    }

    private void requireVisible(PutawayTask t) {
        if (!scope.current().canWarehouse(VIEW, t.getFactoryId(), t.getWarehouseId())) {
            throw new NotFoundException("Putaway task not found");
        }
    }

    private String palletCode(UUID palletId) {
        return jdbc.queryForObject("select code from inv.pallet where id = ?", String.class, palletId);
    }

    private PutawayResponse toResponse(PutawayTask t) {
        return new PutawayResponse(t.getId(), t.getNo(), t.getFactoryId(), t.getWarehouseId(), t.getPalletId(), palletCode(t.getPalletId()), t.getFromBinId(), t.getToBinId(), t.getStatus(),
                t.getCreatedBy(), t.getDoneBy(), t.getDoneAt(), t.getVersion() == null ? 0 : t.getVersion(), false);
    }
}
