package com.pms.wo;

import com.pms.inventory.InventoryClass;
import com.pms.inventory.InventoryPostingService;
import com.pms.inventory.LotQuery;
import com.pms.inventory.LotSpec;
import com.pms.inventory.MovementKind;
import com.pms.inventory.PostingCommand;
import com.pms.inventory.PostingResult;
import com.pms.item.ItemInfo;
import com.pms.item.ItemQuery;
import com.pms.item.UomService;
import com.pms.platform.audit.AuditService;
import com.pms.platform.audit.AuditablePrincipal;
import com.pms.platform.numbering.NumberingService;
import com.pms.platform.scope.FactoryDirectory;
import com.pms.platform.scope.FactoryDirectory.FactoryRef;
import com.pms.platform.scope.ScopeContext;
import com.pms.platform.scope.ScopeGuard;
import com.pms.platform.web.BusinessRuleException;
import com.pms.platform.web.ConflictException;
import com.pms.platform.web.NotFoundException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Work order execution (slice 3c-2). WIP is virtual: issued − returned − consumed − scrapped, derived from wo_movement. Stock reaches the
 * ledger only at the edges: ISSUE_TO_WO and RETURN_FROM_WO (class RAW) and OUTPUT (class FG), always through InventoryPostingService
 * in the caller's transaction, so a failing line rolls back the whole request.
 */
@Service
@Transactional
class WorkOrderExecutionService {

    private static final String VIEW = "WO_VIEW", EXECUTE = "WO_EXECUTE";
    private static final BigDecimal OVER_PRODUCTION = new BigDecimal("1.10");

    private final JdbcTemplate jdbc;
    private final InventoryPostingService posting;
    private final LotQuery lots;
    private final ItemQuery items;
    private final UomService uoms;
    private final WorkOrderService orders;
    private final FactoryDirectory factories;
    private final NumberingService numbering;
    private final ScopeGuard scope;
    private final AuditService audit;
    private final JsonMapper json;
    private final Clock clock;

    WorkOrderExecutionService(JdbcTemplate jdbc, InventoryPostingService posting, LotQuery lots, ItemQuery items, UomService uoms, WorkOrderService orders, FactoryDirectory factories,
                              NumberingService numbering, ScopeGuard scope, AuditService audit, JsonMapper json, Clock clock) {
        this.jdbc = jdbc;
        this.posting = posting;
        this.lots = lots;
        this.items = items;
        this.uoms = uoms;
        this.orders = orders;
        this.factories = factories;
        this.numbering = numbering;
        this.scope = scope;
        this.audit = audit;
        this.json = json;
        this.clock = clock;
    }

    // ------------------------------------------------------------ queries
    @Transactional(readOnly = true)
    List<MovementResponse> movements(UUID woId) {
        Order o = load(woId, false);
        requireView(o);
        return movementsOf("m.wo_id = ?", woId);
    }

    @Transactional(readOnly = true)
    GenealogyResponse genealogy(UUID woId) {
        Order o = load(woId, false);
        requireView(o);
        return new GenealogyResponse(o.id(), o.no(), inputsOf(woId), outputsOf(woId));
    }

    /** Where a lot went (as a component) or where it came from (as an output), limited to factories the caller can view. */
    @Transactional(readOnly = true)
    List<TraceEntry> trace(UUID lotId) {
        Set<UUID> visible = scope.current().factoryIds(VIEW);
        if (visible.isEmpty()) return List.of();
        List<Object> args = new ArrayList<>();
        args.add(lotId);
        args.add(lotId);
        args.addAll(visible);
        String in = String.join(",", java.util.Collections.nCopies(visible.size(), "?"));
        record Hit(UUID woId, String no, UUID factoryId, String role, BigDecimal qty) { }
        List<Hit> hits = jdbc.query("""
                select w.id, w.no, w.factory_id, case when m.kind = 'OUTPUT' then 'OUTPUT' else 'INPUT' end role, sum(m.qty_base) qty
                  from wo.wo_movement m join wo.work_order w on w.id = m.wo_id
                 where m.kind in ('OUTPUT','CONSUME') and (m.lot_id = ? or m.lot_id = ?) and w.factory_id in (""" + in + """
                 ) group by w.id, w.no, w.factory_id, case when m.kind = 'OUTPUT' then 'OUTPUT' else 'INPUT' end order by w.no""",
                (rs, n) -> new Hit(rs.getObject("id", UUID.class), rs.getString("no"), rs.getObject("factory_id", UUID.class), rs.getString("role"), rs.getBigDecimal("qty")),
                args.toArray());
        return hits.stream().map(h -> new TraceEntry(h.woId(), h.no(), h.factoryId(), h.role(), h.qty(),
                "INPUT".equals(h.role()) ? outputsOf(h.woId()) : List.of(), "OUTPUT".equals(h.role()) ? inputsOf(h.woId()) : List.of())).toList();
    }

    // ------------------------------------------------------------ commands
    ExecutionResponse issue(UUID woId, UUID key, IssueRequest req) {
        return run(woId, key, "ISSUE", req, (o, batch) -> {
            requireWarehouse(o, req.warehouseId());
            List<Ln> lines = sorted(req.lines());
            String docNo = docNo(o, "WOISS");
            for (Ln n : lines) {
                ExecLineRequest l = n.l();
                int idx = n.idx();
                Req r = requirement(o, l);
                BigDecimal net = r.issued().subtract(r.returned());
                if (net.add(l.qty()).compareTo(r.required()) > 0) {
                    throw new BusinessRuleException("Line " + l.lineNo() + ": issuing " + plain(l.qty()) + " would exceed the requirement of " + plain(r.required())
                            + " " + r.uom() + " (already issued, net of returns: " + plain(net) + ")");
                }
                PostingResult p = post(o, l, idx, r, MovementKind.ISSUE_TO_WO, InventoryClass.RAW, l.qty().negate(), "WO_ISSUE", batch, req.warehouseId());
                record(o, batch, l, idx, docNo, "ISSUE", r, l.lotId(), p, req.warehouseId(), null);
                jdbc.update("update wo.wo_material_requirement set issued_qty = issued_qty + ? where id = ?", l.qty(), r.id());
            }
            start(o);
        }, null);
    }

    ExecutionResponse returnStock(UUID woId, UUID key, IssueRequest req) {
        return run(woId, key, "RETURN", req, (o, batch) -> {
            requireWarehouse(o, req.warehouseId());
            String docNo = docNo(o, "WORET");
            for (Ln n : sorted(req.lines())) {
                ExecLineRequest l = n.l();
                int idx = n.idx();
                Req r = requirement(o, l);
                checkWip(l, r, "return");
                PostingResult p = post(o, l, idx, r, MovementKind.RETURN_FROM_WO, InventoryClass.RAW, l.qty(), "WO_RETURN", batch, req.warehouseId());
                record(o, batch, l, idx, docNo, "RETURN", r, l.lotId(), p, req.warehouseId(), null);
                jdbc.update("update wo.wo_material_requirement set returned_qty = returned_qty + ? where id = ?", l.qty(), r.id());
            }
        }, null);
    }

    ExecutionResponse consume(UUID woId, UUID key, UseRequest req) {
        return run(woId, key, "CONSUME", req, (o, batch) -> {
            String docNo = docNo(o, "WOCON");
            for (Ln n : sorted(req.lines())) {
                ExecLineRequest l = n.l();
                int idx = n.idx();
                Req r = requirement(o, l);
                checkWip(l, r, "consume");
                record(o, batch, l, idx, docNo, "CONSUME", r, l.lotId(), null, null, null);
                jdbc.update("update wo.wo_material_requirement set consumed_qty = consumed_qty + ? where id = ?", l.qty(), r.id());
            }
        }, null);
    }

    ExecutionResponse scrap(UUID woId, UUID key, UseRequest req) {
        return run(woId, key, "SCRAP", req, (o, batch) -> {
            String docNo = docNo(o, "WOSCR");
            for (Ln n : sorted(req.lines())) {
                ExecLineRequest l = n.l();
                int idx = n.idx();
                if (l.reasonCode() == null || l.reasonCode().isBlank()) throw new BusinessRuleException("Line " + l.lineNo() + ": a scrap reason is required");
                Req r = requirement(o, l);
                checkWip(l, r, "scrap");
                record(o, batch, l, idx, docNo, "SCRAP", r, l.lotId(), null, null, l.reasonCode().trim());
                jdbc.update("update wo.wo_material_requirement set scrapped_qty = scrapped_qty + ? where id = ?", l.qty(), r.id());
            }
        }, null);
    }

    ExecutionResponse output(UUID woId, UUID key, OutputRequest req) {
        return run(woId, key, "OUTPUT", req, (o, batch) -> {
            UUID warehouseId = req.warehouseId() != null ? req.warehouseId() : o.outputWarehouseId();
            if (warehouseId == null) throw new BusinessRuleException("Choose the warehouse the finished goods go to (the order has no output warehouse)");
            requireWarehouse(o, warehouseId);
            ItemInfo item = items.find(o.itemId()).orElseThrow(() -> new BusinessRuleException("Item no longer exists"));
            String uom = req.uom() == null || req.uom().isBlank() ? item.baseUom() : req.uom().trim().toUpperCase();
            if (req.qty().signum() <= 0) throw new BusinessRuleException("Output quantity must be greater than zero");
            BigDecimal base;
            try {
                base = uoms.convert(item.id(), req.qty(), uom, item.baseUom(), 4);
            } catch (BusinessRuleException e) {
                throw new BusinessRuleException("Unit " + uom + " cannot be converted to the item's base unit " + item.baseUom());
            }
            if (base.signum() <= 0) throw new BusinessRuleException("Output quantity is too small to record in " + item.baseUom());
            BigDecimal cap = o.plannedBaseQty().multiply(OVER_PRODUCTION).setScale(4, RoundingMode.HALF_UP);
            if (o.completedBaseQty().add(base).compareTo(cap) > 0) {
                throw new BusinessRuleException("Output would bring the total to " + plain(o.completedBaseQty().add(base)) + " " + item.baseUom() + ", above the limit of "
                        + plain(cap) + " (110% of the planned quantity)");
            }
            LotSpec lot = req.lotNo() == null || req.lotNo().isBlank() ? null : new LotSpec(req.lotNo().trim(), null, req.manufacturedAt(), req.expiresAt());
            List<String> serials = req.serials() == null || req.serials().isEmpty() ? null : req.serials().stream().map(String::trim).toList();
            PostingResult p;
            try {
                p = posting.post(new PostingCommand(o.factoryId(), warehouseId, req.binId(), item.id(), InventoryClass.FG, MovementKind.OUTPUT, req.qty(), uom, lot, serials,
                        "WO_OUTPUT", batch, "0", commandFor(batch, 0), o.id()));
            } catch (BusinessRuleException e) {
                throw new BusinessRuleException("Output: " + e.getMessage());
            }
            String docNo = docNo(o, "WOOUT");
            jdbc.update("""
                    insert into wo.wo_movement(wo_id, kind, batch_id, line_idx, doc_no, item_id, item_code, lot_id, lot_no, qty, uom, qty_base, warehouse_id, bin_id, ledger_id, serials, recorded_by)
                    values (?, 'OUTPUT', ?, 0, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                    o.id(), batch, docNo, item.id(), item.code(), p.lotId(), lot == null ? null : lot.lotNo(), req.qty(), uom, base, warehouseId, req.binId(), p.ledgerId(),
                    serials == null ? null : serials.toArray(new String[0]), currentStaff());
            jdbc.update("update wo.work_order set completed_base_qty = completed_base_qty + ? where id = ?", base, o.id());
            start(o);
        }, null);
    }

    WorkOrderResponse complete(UUID woId) {
        Order o = load(woId, true);
        requireExecute(o);
        if (!"IN_PROGRESS".equals(o.status())) throw new ConflictException("Only an in-progress work order can be completed (current status: " + o.status() + ")");
        if (o.completedBaseQty().signum() <= 0) throw new BusinessRuleException("Record at least one output before completing the work order");
        List<String> open = jdbc.queryForList("""
                select component_code || ' (' || (issued_qty - returned_qty - consumed_qty - scrapped_qty) || ' ' || uom || ')'
                  from wo.wo_material_requirement where wo_id = ? and issued_qty - returned_qty - consumed_qty - scrapped_qty > 0 order by line_no""", String.class, woId);
        if (!open.isEmpty()) throw new BusinessRuleException("Material is still in progress: " + String.join(", ", open) + ". Consume, scrap or return it first");
        jdbc.update("update wo.work_order set status = 'COMPLETED', actual_end = ?, updated_by = ?, updated_at = now(), version = version + 1 where id = ?",
                Timestamp.from(Instant.now(clock)), currentStaff(), woId);
        history(woId, "IN_PROGRESS", "COMPLETED", null);
        WorkOrderResponse res = orders.get(woId);
        audit.record("WORK_ORDER_COMPLETED", "work_order", woId, o.factoryId(), null, res);
        return res;
    }

    // ------------------------------------------------------------ shared flow
    private interface Action { void apply(Order o, UUID batch); }

    private ExecutionResponse run(UUID woId, UUID key, String kind, Object request, Action action, Object unused) {
        Idempotency.lock(jdbc, "wo-" + kind.toLowerCase(), key);
        Order o = load(woId, true);
        requireExecute(o);
        String hash = hash(request);
        List<java.util.Map<String, Object>> prior = jdbc.queryForList("select wo_id, kind, request_hash, user_id from wo.wo_command where command_id = ?", key);
        if (!prior.isEmpty()) {
            java.util.Map<String, Object> p = prior.get(0);
            if (!woId.equals(p.get("wo_id")) || !kind.equals(p.get("kind")) || !hash.equals(p.get("request_hash")) || !currentStaff().equals(p.get("user_id"))) {
                throw new ConflictException("This Idempotency-Key was already used for a different request");
            }
            return new ExecutionResponse(true, orders.get(woId), movementsOf("m.batch_id = ?", key));
        }
        if (!Set.of("RELEASED", "IN_PROGRESS").contains(o.status())) {
            throw new ConflictException("Work order is " + o.status() + "; only released or in-progress orders can be executed");
        }
        action.apply(o, key);
        jdbc.update("insert into wo.wo_command(command_id, wo_id, kind, request_hash, user_id) values (?, ?, ?, ?, ?)", key, woId, kind, hash, currentStaff());
        WorkOrderResponse res = orders.get(woId);
        List<MovementResponse> moves = movementsOf("m.batch_id = ?", key);
        audit.record("WORK_ORDER_" + kind, "work_order", woId, o.factoryId(), null, new ExecutionResponse(false, null, moves));
        return new ExecutionResponse(false, res, moves);
    }

    /** The first stock movement starts the order. */
    private void start(Order o) {
        if ("RELEASED".equals(o.status())) {
            jdbc.update("update wo.work_order set status = 'IN_PROGRESS', actual_start = ?, updated_by = ?, updated_at = now(), version = version + 1 where id = ?",
                    Timestamp.from(Instant.now(clock)), currentStaff(), o.id());
            history(o.id(), "RELEASED", "IN_PROGRESS", null);
        }
    }

    private PostingResult post(Order o, ExecLineRequest l, int idx, Req r, MovementKind kind, InventoryClass cls, BigDecimal signedQty, String docType, UUID batch, UUID warehouseId) {
        LotSpec lot = l.lotId() == null ? null : new LotSpec(null, l.lotId(), null, null);
        List<String> serials = l.serials() == null || l.serials().isEmpty() ? null : l.serials().stream().map(String::trim).toList();
        try {
            return posting.post(new PostingCommand(o.factoryId(), warehouseId, l.binId(), r.itemId(), cls, kind, signedQty, r.uom(), lot, serials,
                    docType, batch, String.valueOf(idx), commandFor(batch, idx), o.id()));
        } catch (BusinessRuleException e) {
            throw new BusinessRuleException("Line " + l.lineNo() + ": " + e.getMessage());
        }
    }

    private void record(Order o, UUID batch, ExecLineRequest l, int idx, String docNo, String kind, Req r, UUID lotId, PostingResult p, UUID warehouseId, String reason) {
        UUID lot = p != null && p.lotId() != null ? p.lotId() : lotId;
        String lotNo = lot == null ? null : lots.find(lot).map(LotQuery.LotInfo::lotNo).orElse(null);
        List<String> serials = l.serials() == null || l.serials().isEmpty() ? null : l.serials().stream().map(String::trim).toList();
        jdbc.update("""
                insert into wo.wo_movement(wo_id, kind, batch_id, line_idx, doc_no, requirement_id, item_id, item_code, lot_id, lot_no, qty, uom, qty_base, warehouse_id, bin_id,
                    ledger_id, reason_code, serials, recorded_by) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                o.id(), kind, batch, idx, docNo, r.id(), r.itemId(), r.itemCode(), lot, lotNo, l.qty(), r.uom(), l.qty(), warehouseId, l.binId(),
                p == null ? null : p.ledgerId(), reason, serials == null ? null : serials.toArray(new String[0]), currentStaff());
    }
    private record Ln(int idx, ExecLineRequest l) { }

    /** Sorts lines into one global order (component line, bin, lot) so concurrent requests lock stock rows consistently, keeping each line's request position. */
    private List<Ln> sorted(List<ExecLineRequest> lines) {
        List<Ln> copy = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) copy.add(new Ln(i, lines.get(i)));
        Comparator<UUID> nullsFirst = Comparator.nullsFirst(Comparator.<UUID>naturalOrder());
        copy.sort(Comparator.comparing((Ln n) -> n.l().lineNo()).thenComparing(n -> n.l().binId(), nullsFirst).thenComparing(n -> n.l().lotId(), nullsFirst).thenComparingInt(Ln::idx));
        return copy;
    }

    // ------------------------------------------------------------ rules
    private record Req(UUID id, int lineNo, UUID itemId, String itemCode, BigDecimal required, String uom, BigDecimal issued, BigDecimal consumed, BigDecimal returned, BigDecimal scrapped) { }

    private Req requirement(Order o, ExecLineRequest l) {
        if (l.qty() == null || l.qty().signum() <= 0) throw new BusinessRuleException("Line " + l.lineNo() + ": quantity must be greater than zero");
        try {
            return jdbc.queryForObject("""
                    select id, line_no, component_item_id, component_code, required_qty, uom, issued_qty, consumed_qty, returned_qty, scrapped_qty
                      from wo.wo_material_requirement where wo_id = ? and line_no = ? for update""",
                    (rs, n) -> new Req(rs.getObject("id", UUID.class), rs.getInt("line_no"), rs.getObject("component_item_id", UUID.class), rs.getString("component_code"),
                            rs.getBigDecimal("required_qty"), rs.getString("uom"), rs.getBigDecimal("issued_qty"), rs.getBigDecimal("consumed_qty"), rs.getBigDecimal("returned_qty"),
                            rs.getBigDecimal("scrapped_qty")), o.id(), l.lineNo());
        } catch (EmptyResultDataAccessException e) {
            throw new BusinessRuleException("Line " + l.lineNo() + ": the work order has no material requirement " + l.lineNo());
        }
    }

    /** What is physically still with the order for this component lot: issued − returned − consumed − scrapped. */
    private void checkWip(ExecLineRequest l, Req r, String verb) {
        BigDecimal wip = jdbc.queryForObject("""
                select coalesce(sum(case when kind = 'ISSUE' then qty_base else -qty_base end), 0) from wo.wo_movement
                 where requirement_id = ? and lot_id is not distinct from ?""", BigDecimal.class, r.id(), l.lotId());
        if (l.qty().compareTo(wip) > 0) {
            throw new BusinessRuleException("Line " + l.lineNo() + ": cannot " + verb + " " + plain(l.qty()) + " " + r.uom() + " of " + r.itemCode()
                    + (l.lotId() == null ? "" : " from that lot") + "; only " + plain(wip) + " is with the work order");
        }
    }

    private void requireWarehouse(Order o, UUID warehouseId) {
        // posting validates that the warehouse belongs to the factory; this gives a clearer message first
        if (warehouseId == null) throw new BusinessRuleException("A warehouse is required");
    }

    private void requireView(Order o) {
        if (!scope.current().can(VIEW, o.factoryId())) throw new NotFoundException("Work order not found");
    }

    private void requireExecute(Order o) {
        ScopeContext ctx = scope.current();
        if (!ctx.can(VIEW, o.factoryId())) throw new NotFoundException("Work order not found");
        if (!ctx.can(EXECUTE, o.factoryId())) throw new AccessDeniedException("Missing " + EXECUTE + " for this factory");
    }

    // ------------------------------------------------------------ persistence helpers
    private record Order(UUID id, String no, UUID factoryId, UUID itemId, String status, BigDecimal plannedBaseQty, BigDecimal completedBaseQty, UUID outputWarehouseId) { }

    private Order load(UUID id, boolean lock) {
        try {
            return jdbc.queryForObject("select id, no, factory_id, item_id, status, planned_base_qty, completed_base_qty, output_warehouse_id from wo.work_order where id = ?"
                    + (lock ? " for update" : ""), (rs, n) -> new Order(rs.getObject("id", UUID.class), rs.getString("no"), rs.getObject("factory_id", UUID.class),
                    rs.getObject("item_id", UUID.class), rs.getString("status"), rs.getBigDecimal("planned_base_qty"), rs.getBigDecimal("completed_base_qty"),
                    rs.getObject("output_warehouse_id", UUID.class)), id);
        } catch (EmptyResultDataAccessException e) {
            throw new NotFoundException("Work order not found");
        }
    }

    private String docNo(Order o, String type) {
        FactoryRef ref = factories.find(o.factoryId()).orElseThrow(() -> new NotFoundException("Factory not found"));
        return numbering.next(ref.id(), ref.code(), type, ZoneId.of(ref.timezone()));
    }

    private void history(UUID woId, String from, String to, String reason) {
        jdbc.update("insert into wo.wo_status_history(wo_id, from_status, to_status, reason, changed_by) values (?, ?, ?, ?, ?)", woId, from, to, reason, currentStaff());
    }

    private List<MovementResponse> movementsOf(String where, Object arg) {
        return jdbc.query("""
                select m.id, m.kind, m.doc_no, r.line_no, m.item_id, m.item_code, m.lot_id, m.lot_no, m.qty, m.uom, m.warehouse_id, m.bin_id, m.ledger_id, m.reason_code,
                       m.serials, m.recorded_by, m.recorded_at
                  from wo.wo_movement m left join wo.wo_material_requirement r on r.id = m.requirement_id
                 where """ + " " + where + " order by m.recorded_at, m.line_idx",
                (rs, n) -> {
                    java.sql.Array arr = rs.getArray("serials");
                    return new MovementResponse(rs.getObject("id", UUID.class), rs.getString("kind"), rs.getString("doc_no"), (Integer) rs.getObject("line_no"),
                            rs.getObject("item_id", UUID.class), rs.getString("item_code"), rs.getObject("lot_id", UUID.class), rs.getString("lot_no"), rs.getBigDecimal("qty"),
                            rs.getString("uom"), rs.getObject("warehouse_id", UUID.class), rs.getObject("bin_id", UUID.class), rs.getObject("ledger_id", UUID.class),
                            rs.getString("reason_code"), arr == null ? List.of() : Arrays.asList((String[]) arr.getArray()), rs.getObject("recorded_by", UUID.class),
                            rs.getTimestamp("recorded_at").toInstant());
                }, arg);
    }

    private List<GenealogyInput> inputsOf(UUID woId) {
        return jdbc.query("""
                select r.component_item_id, r.component_code, m.lot_id, m.lot_no,
                       sum(case when m.kind = 'ISSUE' then m.qty_base else 0 end) issued, sum(case when m.kind = 'RETURN' then m.qty_base else 0 end) returned,
                       sum(case when m.kind = 'CONSUME' then m.qty_base else 0 end) consumed, sum(case when m.kind = 'SCRAP' then m.qty_base else 0 end) scrapped
                  from wo.wo_movement m join wo.wo_material_requirement r on r.id = m.requirement_id where m.wo_id = ?
                 group by r.component_item_id, r.component_code, m.lot_id, m.lot_no order by r.component_code, m.lot_no""",
                (rs, n) -> new GenealogyInput(rs.getObject("component_item_id", UUID.class), rs.getString("component_code"), rs.getObject("lot_id", UUID.class), rs.getString("lot_no"),
                        rs.getBigDecimal("issued"), rs.getBigDecimal("returned"), rs.getBigDecimal("consumed"), rs.getBigDecimal("scrapped")), woId);
    }

    private List<GenealogyOutput> outputsOf(UUID woId) {
        return jdbc.query("""
                select item_id, item_code, lot_id, lot_no, sum(qty_base) qty from wo.wo_movement where wo_id = ? and kind = 'OUTPUT'
                 group by item_id, item_code, lot_id, lot_no order by lot_no""",
                (rs, n) -> new GenealogyOutput(rs.getObject("item_id", UUID.class), rs.getString("item_code"), rs.getObject("lot_id", UUID.class), rs.getString("lot_no"), rs.getBigDecimal("qty")), woId);
    }

    private static UUID commandFor(UUID batch, int idx) {
        return UUID.nameUUIDFromBytes((batch + ":" + idx).getBytes(StandardCharsets.UTF_8));
    }

    private String hash(Object request) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsString(request).getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String plain(BigDecimal n) {
        return n.stripTrailingZeros().toPlainString();
    }

    private static UUID currentStaff() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof AuditablePrincipal p) return p.auditId();
        throw new AccessDeniedException("Not authenticated");
    }
}
