package com.pms.wo;

import com.pms.inventory.InventoryClass;
import com.pms.inventory.InventoryPostingService;
import com.pms.inventory.InventoryTraceQuery;
import com.pms.inventory.LotQuery;
import com.pms.inventory.LotSpec;
import com.pms.inventory.MovementKind;
import com.pms.inventory.PostingCommand;
import com.pms.inventory.PostingResult;
import com.pms.inventory.ReservationService;
import com.pms.item.ItemInfo;
import com.pms.item.ItemQuery;
import com.pms.item.UomService;
import com.pms.platform.audit.AuditService;
import com.pms.platform.idempotency.Idempotency;
import com.pms.platform.audit.AuditablePrincipal;
import com.pms.platform.audit.AuditService;
import com.pms.platform.idempotency.Idempotency;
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
import java.sql.Array;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Work order execution (slices 3c-2 & 3c-3): issue (consuming reservations), return, consume, scrap, output (with serial_policy),
 * start, defects, complete (releasing remaining reservations), genealogy, and forward/backward trace across lots, serials, and pallets.
 */
@Service
@Transactional
class WorkOrderExecutionService {

    private static final String VIEW = "WO_VIEW", EXECUTE = "WO_EXECUTE";
    private static final BigDecimal OVER_PRODUCTION = new BigDecimal("1.10");
    private static final Set<String> SEVERITIES = Set.of("MINOR", "MAJOR", "CRITICAL");

    record TracePage(List<TraceEntry> items, long totalCount) { }

    record DefectPage(List<DefectResponse> items, long totalCount) { }

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate namedJdbc;
    private final InventoryPostingService posting;
    private final ReservationService reservations;
    private final LotQuery lots;
    private final InventoryTraceQuery traceQuery;
    private final ItemQuery items;
    private final UomService uoms;
    private final WorkOrderService orders;
    private final FactoryDirectory factories;
    private final NumberingService numbering;
    private final ScopeGuard scope;
    private final AuditService audit;
    private final JsonMapper json;
    private final Clock clock;

    WorkOrderExecutionService(JdbcTemplate jdbc, NamedParameterJdbcTemplate namedJdbc, InventoryPostingService posting,
                              ReservationService reservations, LotQuery lots, InventoryTraceQuery traceQuery,
                              ItemQuery items, UomService uoms, WorkOrderService orders, FactoryDirectory factories,
                              NumberingService numbering, ScopeGuard scope, AuditService audit, JsonMapper json, Clock clock) {
        this.jdbc = jdbc;
        this.namedJdbc = namedJdbc;
        this.posting = posting;
        this.reservations = reservations;
        this.lots = lots;
        this.traceQuery = traceQuery;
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
        Set<UUID> visible = scope.current().factoryIds(VIEW);
        return new GenealogyResponse(o.id(), o.no(), inputsOf(woId, visible), outputsOf(woId, visible));
    }

    @Transactional(readOnly = true)
    DefectPage defects(UUID woId, int page, int size) {
        Order o = load(woId, false);
        requireView(o);
        int clampedSize = Math.max(1, Math.min(200, size));
        int clampedPage = Math.max(0, page);
        long total = jdbc.queryForObject("select count(*) from wo.wo_defect where wo_id = ?", Long.class, woId);
        List<DefectResponse> rows = jdbc.query("""
                select id, doc_no, operation_seq, item_id, item_code, lot_id, lot_no, qty, uom, defect_code, severity, note, serials, recorded_by, recorded_at
                  from wo.wo_defect where wo_id = ? order by recorded_at desc, id limit ? offset ?""",
                (rs, n) -> mapDefect(rs), woId, clampedSize, (long) clampedPage * clampedSize);
        return new DefectPage(rows, total);
    }

    /** Forward or backward trace by lotId, lotNo, serialNo, or palletCode, scoped to factories the caller can view. */
    @Transactional(readOnly = true)
    TracePage trace(UUID lotId, String lotNo, String serialNo, String palletCode, int page, int size) {
        Set<UUID> visible = scope.current().factoryIds(VIEW);
        if (visible.isEmpty()) {
            return new TracePage(List.of(), 0);
        }
        Set<UUID> targetLotIds = new LinkedHashSet<>();
        Set<String> targetSerials = new LinkedHashSet<>();
        if (lotId != null) {
            targetLotIds.add(lotId);
        }
        if (lotNo != null && !lotNo.isBlank()) {
            traceQuery.findLotsByNo(lotNo).forEach(l -> targetLotIds.add(l.id()));
        }
        if (serialNo != null && !serialNo.isBlank()) {
            String sn = serialNo.trim();
            targetSerials.add(sn);
            traceQuery.findSerialsByNo(sn).forEach(sr -> {
                if (sr.lotId() != null && sr.factoryId() != null && visible.contains(sr.factoryId())) {
                    targetLotIds.add(sr.lotId());
                }
            });
        }
        if (palletCode != null && !palletCode.isBlank()) {
            traceQuery.findPalletByCode(palletCode, visible).ifPresent(pd -> {
                for (InventoryTraceQuery.PalletLine pl : pd.contents()) {
                    if (pl.lotId() != null) {
                        targetLotIds.add(pl.lotId());
                    }
                    targetSerials.addAll(pl.serials());
                }
            });
        }
        if (targetLotIds.isEmpty() && targetSerials.isEmpty()) {
            return new TracePage(List.of(), 0);
        }

        List<String> matchClauses = new ArrayList<>();
        MapSqlParameterSource params = new MapSqlParameterSource("visible", visible);
        if (!targetLotIds.isEmpty()) {
            matchClauses.add("m.lot_id in (:lotIds)");
            params.addValue("lotIds", targetLotIds);
        }
        if (!targetSerials.isEmpty()) {
            matchClauses.add("exists (select 1 from unnest(m.serials) s where s in (:serials))");
            params.addValue("serials", targetSerials);
        }

        String baseSql = """
                from wo.wo_movement m
                join wo.work_order w on w.id = m.wo_id
               where m.kind in ('OUTPUT', 'CONSUME')
                 and w.factory_id in (:visible)
                 and (""" + String.join(" or ", matchClauses) + ")";

        record Hit(UUID woId, String no, UUID factoryId, String role, BigDecimal qty) { }
        List<Hit> allHits = namedJdbc.query("""
                select w.id, w.no, w.factory_id,
                       case when m.kind = 'OUTPUT' then 'OUTPUT' else 'INPUT' end role,
                       sum(m.qty_base) qty
                """ + baseSql + """
                 group by w.id, w.no, w.factory_id, case when m.kind = 'OUTPUT' then 'OUTPUT' else 'INPUT' end
                 order by w.no, role""",
                params,
                (rs, n) -> new Hit(rs.getObject("id", UUID.class), rs.getString("no"),
                        rs.getObject("factory_id", UUID.class), rs.getString("role"), rs.getBigDecimal("qty")));

        int clampedSize = Math.max(1, Math.min(200, size));
        int clampedPage = Math.max(0, page);
        int from = Math.min(allHits.size(), clampedPage * clampedSize);
        int to = Math.min(allHits.size(), from + clampedSize);
        List<TraceEntry> entries = allHits.subList(from, to).stream()
                .map(h -> new TraceEntry(h.woId(), h.no(), h.factoryId(), h.role(), h.qty(),
                        "INPUT".equals(h.role()) ? outputsOf(h.woId(), visible) : List.of(),
                        "OUTPUT".equals(h.role()) ? inputsOf(h.woId(), visible) : List.of()))
                .toList();
        return new TracePage(entries, allHits.size());
    }

    // ------------------------------------------------------------ commands
    WorkOrderResponse start(UUID woId, UUID key) {
        if (key != null) {
            Idempotency.lock(jdbc, "wo-start", key);
        }
        Order o = load(woId, true);
        requireExecute(o);
        if (key != null) {
            String hash = hash(Map.of("woId", woId));
            List<Map<String, Object>> prior = jdbc.queryForList("select wo_id, kind, request_hash, user_id from wo.wo_command where command_id = ?", key);
            if (!prior.isEmpty()) {
                Map<String, Object> p = prior.get(0);
                if (!woId.equals(p.get("wo_id")) || !"START".equals(p.get("kind")) || !hash.equals(p.get("request_hash")) || !currentStaff().equals(p.get("user_id"))) {
                    throw new ConflictException("IDEMPOTENCY_KEY_REUSED", "This Idempotency-Key was already used for a different request");
                }
                return orders.get(woId);
            }
            if (!"RELEASED".equals(o.status())) {
                throw new ConflictException("Only a released work order can be started (current status: " + o.status() + ")");
            }
            startOrder(o);
            jdbc.update("insert into wo.wo_command(command_id, wo_id, kind, request_hash, user_id) values (?, ?, 'START', ?, ?)", key, woId, hash, currentStaff());
        } else {
            if (!"RELEASED".equals(o.status())) {
                throw new ConflictException("Only a released work order can be started (current status: " + o.status() + ")");
            }
            startOrder(o);
        }
        WorkOrderResponse res = orders.get(woId);
        audit.record("WORK_ORDER_STARTED", "work_order", woId, o.factoryId(), null, res);
        return res;
    }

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
                reservations.consumeForIssue(req.warehouseId(), l.binId(), r.itemId(), l.lotId(), InventoryClass.RAW,
                        l.qty(), "WORK_ORDER", o.id(), r.id());
                PostingResult p = post(o, l, idx, r, MovementKind.ISSUE_TO_WO, InventoryClass.RAW, l.qty().negate(), "WO_ISSUE", batch, req.warehouseId());
                record(o, batch, l, idx, docNo, "ISSUE", r, l.lotId(), p, req.warehouseId(), null);
                jdbc.update("update wo.wo_material_requirement set issued_qty = issued_qty + ? where id = ?", l.qty(), r.id());

                BigDecimal newNet = r.issued().add(l.qty()).subtract(r.returned());
                BigDecimal maxKeep = r.required().subtract(newNet).max(BigDecimal.ZERO);
                BigDecimal remainingReserved = reservations.trimExcessForLine("WORK_ORDER", o.id(), r.id(), maxKeep, "ISSUED_ALTERNATE", currentStaff());
                jdbc.update("update wo.wo_material_requirement set reserved_qty = ? where id = ?", remainingReserved, r.id());
            }
            startOrder(o);
        });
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
        });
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
        });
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
        });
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
            List<String> serials = resolveOutputSerials(item, base, req.serials());
            PostingResult p;
            try {
                p = posting.post(new PostingCommand(o.factoryId(), warehouseId, req.binId(), item.id(), InventoryClass.FG, MovementKind.OUTPUT, req.qty(), uom, lot, serials,
                        "WO_OUTPUT", batch, "0", commandFor(batch, 0), o.id()));
            } catch (BusinessRuleException e) {
                throw new BusinessRuleException(e.code(), "Output: " + e.getMessage(), e.details());
            }
            String docNo = docNo(o, "WOOUT");
            jdbc.update("""
                    insert into wo.wo_movement(wo_id, kind, batch_id, line_idx, doc_no, item_id, item_code, lot_id, lot_no, qty, uom, qty_base, warehouse_id, bin_id, ledger_id, serials, recorded_by)
                    values (?, 'OUTPUT', ?, 0, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                    o.id(), batch, docNo, item.id(), item.code(), p.lotId(), lot == null ? null : lot.lotNo(), req.qty(), uom, base, warehouseId, req.binId(), p.ledgerId(),
                    serials == null ? null : serials.toArray(new String[0]), currentStaff());
            jdbc.update("update wo.work_order set completed_base_qty = completed_base_qty + ? where id = ?", base, o.id());
            startOrder(o);
        });
    }

    DefectExecutionResponse recordDefect(UUID woId, UUID key, DefectRequest req) {
        Idempotency.lock(jdbc, "wo-defect", key);
        Order o = load(woId, true);
        requireExecute(o);
        String hash = hash(req);
        List<Map<String, Object>> prior = jdbc.queryForList("select wo_id, kind, request_hash, user_id from wo.wo_command where command_id = ?", key);
        if (!prior.isEmpty()) {
            Map<String, Object> p = prior.get(0);
            if (!woId.equals(p.get("wo_id")) || !"DEFECT".equals(p.get("kind")) || !hash.equals(p.get("request_hash")) || !currentStaff().equals(p.get("user_id"))) {
                throw new ConflictException("IDEMPOTENCY_KEY_REUSED", "This Idempotency-Key was already used for a different request");
            }
            return new DefectExecutionResponse(true, orders.get(woId), loadDefectByBatch(key));
        }
        if (!Set.of("RELEASED", "IN_PROGRESS").contains(o.status())) {
            throw new ConflictException("Work order is " + o.status() + "; only released or in-progress orders can record defects");
        }
        if (req.qty() == null || req.qty().signum() <= 0) {
            throw new BusinessRuleException("Defect quantity must be greater than zero");
        }
        String severity = req.severity() == null || req.severity().isBlank() ? "MINOR" : req.severity().trim().toUpperCase(Locale.ROOT);
        if (!SEVERITIES.contains(severity)) {
            throw new BusinessRuleException("Invalid severity: " + req.severity());
        }
        if (req.operationSeq() != null) {
            Integer count = jdbc.queryForObject("select count(*) from wo.wo_operation where wo_id = ? and seq = ?", Integer.class, woId, req.operationSeq());
            if (count == null || count == 0) {
                throw new BusinessRuleException("Operation sequence " + req.operationSeq() + " does not exist on this work order");
            }
        }
        ItemInfo item = items.find(o.itemId()).orElseThrow(() -> new BusinessRuleException("Item no longer exists"));
        UUID lotId = req.lotId();
        String lotNo = req.lotNo() == null || req.lotNo().isBlank() ? null : req.lotNo().trim();
        if (lotId != null) {
            LotQuery.LotInfo info = lots.find(lotId).orElseThrow(() -> new BusinessRuleException("Lot not found"));
            if (!info.itemId().equals(item.id())) {
                throw new BusinessRuleException("The lot does not belong to this work order item");
            }
            lotNo = info.lotNo();
        } else if (lotNo != null) {
            for (InventoryTraceQuery.LotRef lr : traceQuery.findLotsByNo(lotNo)) {
                if (lr.itemId().equals(item.id())) {
                    lotId = lr.id();
                    break;
                }
            }
        }
        List<String> serials = req.serials() == null || req.serials().isEmpty() ? null : req.serials().stream().map(String::trim).toList();
        String docNo = docNo(o, "WODEF");
        jdbc.update("""
                insert into wo.wo_defect(wo_id, batch_id, doc_no, operation_seq, item_id, item_code, lot_id, lot_no, qty, uom,
                    defect_code, severity, note, serials, recorded_by)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                woId, key, docNo, req.operationSeq(), item.id(), item.code(), lotId, lotNo, req.qty(), item.baseUom(),
                req.defectCode().trim().toUpperCase(Locale.ROOT), severity, req.note() == null ? null : req.note().trim(),
                serials == null ? null : serials.toArray(new String[0]), currentStaff());
        jdbc.update("insert into wo.wo_command(command_id, wo_id, kind, request_hash, user_id) values (?, ?, 'DEFECT', ?, ?)", key, woId, hash, currentStaff());
        DefectResponse defect = loadDefectByBatch(key);
        audit.record("WORK_ORDER_DEFECT", "work_order", woId, o.factoryId(), null, defect);
        return new DefectExecutionResponse(false, orders.get(woId), defect);
    }

    WorkOrderResponse complete(UUID woId, UUID key) {
        if (key != null) {
            Idempotency.lock(jdbc, "wo-complete", key);
        }
        Order o = load(woId, true);
        requireExecute(o);
        if (key != null) {
            String hash = hash(Map.of("woId", woId));
            List<Map<String, Object>> prior = jdbc.queryForList("select wo_id, kind, request_hash, user_id from wo.wo_command where command_id = ?", key);
            if (!prior.isEmpty()) {
                Map<String, Object> p = prior.get(0);
                if (!woId.equals(p.get("wo_id")) || !"COMPLETE".equals(p.get("kind")) || !hash.equals(p.get("request_hash")) || !currentStaff().equals(p.get("user_id"))) {
                    throw new ConflictException("IDEMPOTENCY_KEY_REUSED", "This Idempotency-Key was already used for a different request");
                }
                return orders.get(woId);
            }
        }
        if (!"IN_PROGRESS".equals(o.status())) throw new ConflictException("Only an in-progress work order can be completed (current status: " + o.status() + ")");
        if (o.completedBaseQty().signum() <= 0) throw new BusinessRuleException("Record at least one output before completing the work order");
        List<String> open = jdbc.queryForList("""
                select component_code || ' (' || (issued_qty - returned_qty - consumed_qty - scrapped_qty) || ' ' || uom || ')'
                  from wo.wo_material_requirement where wo_id = ? and issued_qty - returned_qty - consumed_qty - scrapped_qty > 0 order by line_no""", String.class, woId);
        if (!open.isEmpty()) throw new BusinessRuleException("Material is still in progress: " + String.join(", ", open) + ". Consume, scrap or return it first");

        reservations.releaseAllForSource("WORK_ORDER", woId, "WORK_ORDER_COMPLETED", currentStaff());
        jdbc.update("update wo.wo_material_requirement set reserved_qty = 0 where wo_id = ?", woId);

        jdbc.update("update wo.work_order set status = 'COMPLETED', actual_end = ?, updated_by = ?, updated_at = now(), version = version + 1 where id = ?",
                Timestamp.from(Instant.now(clock)), currentStaff(), woId);
        history(woId, "IN_PROGRESS", "COMPLETED", null);
        if (key != null) {
            jdbc.update("insert into wo.wo_command(command_id, wo_id, kind, request_hash, user_id) values (?, ?, 'COMPLETE', ?, ?)",
                    key, woId, hash(Map.of("woId", woId)), currentStaff());
        }
        WorkOrderResponse res = orders.get(woId);
        audit.record("WORK_ORDER_COMPLETED", "work_order", woId, o.factoryId(), null, res);
        return res;
    }

    // ------------------------------------------------------------ shared flow
    private interface Action { void apply(Order o, UUID batch); }

    private ExecutionResponse run(UUID woId, UUID key, String kind, Object request, Action action) {
        Idempotency.lock(jdbc, "wo-" + kind.toLowerCase(), key);
        Order o = load(woId, true);
        requireExecute(o);
        String hash = hash(request);
        List<Map<String, Object>> prior = jdbc.queryForList("select wo_id, kind, request_hash, user_id from wo.wo_command where command_id = ?", key);
        if (!prior.isEmpty()) {
            Map<String, Object> p = prior.get(0);
            if (!woId.equals(p.get("wo_id")) || !kind.equals(p.get("kind")) || !hash.equals(p.get("request_hash")) || !currentStaff().equals(p.get("user_id"))) {
                throw new ConflictException("IDEMPOTENCY_KEY_REUSED", "This Idempotency-Key was already used for a different request");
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

    private void startOrder(Order o) {
        if ("RELEASED".equals(o.status())) {
            jdbc.update("update wo.work_order set status = 'IN_PROGRESS', actual_start = ?, updated_by = ?, updated_at = now(), version = version + 1 where id = ?",
                    Timestamp.from(Instant.now(clock)), currentStaff(), o.id());
            history(o.id(), "RELEASED", "IN_PROGRESS", null);
        }
    }

    private List<String> resolveOutputSerials(ItemInfo item, BigDecimal baseQty, List<String> requested) {
        List<String> cleaned = requested == null || requested.isEmpty() ? null : requested.stream().map(String::trim).toList();
        if (!item.serialTracked() || cleaned != null) {
            return cleaned;
        }
        Map<String, Object> policy = item.serialPolicy();
        if (policy == null) {
            return null;
        }
        String assignAt = str(policy.get("assignAt"), str(policy.get("assign_at"), "OUTPUT")).toUpperCase(Locale.ROOT);
        if (!"OUTPUT".equals(assignAt)) {
            return null;
        }
        String mode = str(policy.get("mode"), "").toUpperCase(Locale.ROOT);
        boolean autoGen = "AUTO".equals(mode) || "true".equalsIgnoreCase(str(policy.get("autoGenerate"), "false"));
        if (!autoGen) {
            return null;
        }
        if (baseQty.stripTrailingZeros().scale() > 0) {
            throw new BusinessRuleException("A serial tracked item can only move in whole units");
        }
        int count = baseQty.intValueExact();
        if (count <= 0) {
            return null;
        }
        String prefix = str(policy.get("prefix"), item.code());
        String separator = policy.containsKey("separator") ? String.valueOf(policy.get("separator")) : "-";
        int padLength = 6;
        Object rawPad = policy.get("padLength");
        if (rawPad instanceof Number n) {
            padLength = Math.max(1, Math.min(16, n.intValue()));
        }
        long end = jdbc.queryForObject("""
                insert into wo.serial_counter(item_id, last_val) values (?, ?)
                on conflict (item_id) do update set last_val = wo.serial_counter.last_val + excluded.last_val
                returning last_val""", Long.class, item.id(), (long) count);
        long start = end - count + 1;
        List<String> out = new ArrayList<>(count);
        String fmt = "%0" + padLength + "d";
        for (long i = start; i <= end; i++) {
            out.add(prefix + separator + String.format(fmt, i));
        }
        return out;
    }

    private static String str(Object val, String fallback) {
        if (val == null) return fallback;
        String s = val.toString().trim();
        return s.isEmpty() ? fallback : s;
    }

    private PostingResult post(Order o, ExecLineRequest l, int idx, Req r, MovementKind kind, InventoryClass cls, BigDecimal signedQty, String docType, UUID batch, UUID warehouseId) {
        LotSpec lot = l.lotId() == null ? null : new LotSpec(null, l.lotId(), null, null);
        List<String> serials = l.serials() == null || l.serials().isEmpty() ? null : l.serials().stream().map(String::trim).toList();
        try {
            return posting.post(new PostingCommand(o.factoryId(), warehouseId, l.binId(), r.itemId(), cls, kind, signedQty, r.uom(), lot, serials,
                    docType, batch, String.valueOf(idx), commandFor(batch, idx), o.id(), l.expiredOverrideReason()));
        } catch (BusinessRuleException e) {
            throw new BusinessRuleException(e.code(), "Line " + l.lineNo() + ": " + e.getMessage(), e.details());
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

    private DefectResponse loadDefectByBatch(UUID batchId) {
        return jdbc.queryForObject("""
                select id, doc_no, operation_seq, item_id, item_code, lot_id, lot_no, qty, uom, defect_code, severity, note, serials, recorded_by, recorded_at
                  from wo.wo_defect where batch_id = ?""", (rs, n) -> mapDefect(rs), batchId);
    }

    private static DefectResponse mapDefect(java.sql.ResultSet rs) throws java.sql.SQLException {
        Array arr = rs.getArray("serials");
        return new DefectResponse(rs.getObject("id", UUID.class), rs.getString("doc_no"), (Integer) rs.getObject("operation_seq"),
                rs.getObject("item_id", UUID.class), rs.getString("item_code"), rs.getObject("lot_id", UUID.class),
                rs.getString("lot_no"), rs.getBigDecimal("qty"), rs.getString("uom"), rs.getString("defect_code"),
                rs.getString("severity"), rs.getString("note"), arr == null ? List.of() : Arrays.asList((String[]) arr.getArray()),
                rs.getObject("recorded_by", UUID.class), rs.getTimestamp("recorded_at").toInstant());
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
                    Array arr = rs.getArray("serials");
                    return new MovementResponse(rs.getObject("id", UUID.class), rs.getString("kind"), rs.getString("doc_no"), (Integer) rs.getObject("line_no"),
                            rs.getObject("item_id", UUID.class), rs.getString("item_code"), rs.getObject("lot_id", UUID.class), rs.getString("lot_no"), rs.getBigDecimal("qty"),
                            rs.getString("uom"), rs.getObject("warehouse_id", UUID.class), rs.getObject("bin_id", UUID.class), rs.getObject("ledger_id", UUID.class),
                            rs.getString("reason_code"), arr == null ? List.of() : Arrays.asList((String[]) arr.getArray()), rs.getObject("recorded_by", UUID.class),
                            rs.getTimestamp("recorded_at").toInstant());
                }, arg);
    }

    private List<GenealogyInput> inputsOf(UUID woId, Set<UUID> visible) {
        Map<String, LinkedHashSet<String>> serialsByKey = new HashMap<>();
        jdbc.query("select r.component_item_id, m.lot_id, m.serials from wo.wo_movement m join wo.wo_material_requirement r on r.id = m.requirement_id where m.wo_id = ? and m.serials is not null",
                rs -> {
                    String k = rs.getObject("component_item_id", UUID.class) + "|" + rs.getObject("lot_id", UUID.class);
                    Array arr = rs.getArray("serials");
                    if (arr != null) {
                        serialsByKey.computeIfAbsent(k, x -> new LinkedHashSet<>()).addAll(Arrays.asList((String[]) arr.getArray()));
                    }
                }, woId);

        record RawIn(UUID itemId, String code, UUID lotId, String lotNo, BigDecimal issued, BigDecimal returned, BigDecimal consumed, BigDecimal scrapped) { }
        List<RawIn> raw = jdbc.query("""
                select r.component_item_id, r.component_code, m.lot_id, m.lot_no,
                       sum(case when m.kind = 'ISSUE' then m.qty_base else 0 end) issued, sum(case when m.kind = 'RETURN' then m.qty_base else 0 end) returned,
                       sum(case when m.kind = 'CONSUME' then m.qty_base else 0 end) consumed, sum(case when m.kind = 'SCRAP' then m.qty_base else 0 end) scrapped
                  from wo.wo_movement m join wo.wo_material_requirement r on r.id = m.requirement_id where m.wo_id = ?
                 group by r.component_item_id, r.component_code, m.lot_id, m.lot_no order by r.component_code, m.lot_no""",
                (rs, n) -> new RawIn(rs.getObject("component_item_id", UUID.class), rs.getString("component_code"),
                        rs.getObject("lot_id", UUID.class), rs.getString("lot_no"),
                        rs.getBigDecimal("issued"), rs.getBigDecimal("returned"), rs.getBigDecimal("consumed"), rs.getBigDecimal("scrapped")), woId);

        Set<UUID> lotIds = new HashSet<>();
        for (RawIn r : raw) if (r.lotId() != null) lotIds.add(r.lotId());
        Map<UUID, List<InventoryTraceQuery.PalletSummary>> palletsByLot = traceQuery.palletsForLots(lotIds, visible);

        return raw.stream().map(r -> new GenealogyInput(
                r.itemId(), r.code(), r.lotId(), r.lotNo(), r.issued(), r.returned(), r.consumed(), r.scrapped(),
                List.copyOf(serialsByKey.getOrDefault(r.itemId() + "|" + r.lotId(), new LinkedHashSet<>())),
                toPalletRefs(r.lotId() == null ? List.of() : palletsByLot.getOrDefault(r.lotId(), List.of()))
        )).toList();
    }

    private List<GenealogyOutput> outputsOf(UUID woId, Set<UUID> visible) {
        Map<String, LinkedHashSet<String>> serialsByKey = new HashMap<>();
        jdbc.query("select item_id, lot_id, serials from wo.wo_movement where wo_id = ? and kind = 'OUTPUT' and serials is not null",
                rs -> {
                    String k = rs.getObject("item_id", UUID.class) + "|" + rs.getObject("lot_id", UUID.class);
                    Array arr = rs.getArray("serials");
                    if (arr != null) {
                        serialsByKey.computeIfAbsent(k, x -> new LinkedHashSet<>()).addAll(Arrays.asList((String[]) arr.getArray()));
                    }
                }, woId);

        record RawOut(UUID itemId, String code, UUID lotId, String lotNo, BigDecimal qty) { }
        List<RawOut> raw = jdbc.query("""
                select item_id, item_code, lot_id, lot_no, sum(qty_base) qty from wo.wo_movement where wo_id = ? and kind = 'OUTPUT'
                 group by item_id, item_code, lot_id, lot_no order by lot_no""",
                (rs, n) -> new RawOut(rs.getObject("item_id", UUID.class), rs.getString("item_code"),
                        rs.getObject("lot_id", UUID.class), rs.getString("lot_no"), rs.getBigDecimal("qty")), woId);

        Set<UUID> lotIds = new HashSet<>();
        for (RawOut r : raw) if (r.lotId() != null) lotIds.add(r.lotId());
        Map<UUID, List<InventoryTraceQuery.PalletSummary>> palletsByLot = traceQuery.palletsForLots(lotIds, visible);

        return raw.stream().map(r -> new GenealogyOutput(
                r.itemId(), r.code(), r.lotId(), r.lotNo(), r.qty(),
                List.copyOf(serialsByKey.getOrDefault(r.itemId() + "|" + r.lotId(), new LinkedHashSet<>())),
                toPalletRefs(r.lotId() == null ? List.of() : palletsByLot.getOrDefault(r.lotId(), List.of()))
        )).toList();
    }

    private static List<PalletSummaryRef> toPalletRefs(List<InventoryTraceQuery.PalletSummary> list) {
        return list.stream().map(p -> new PalletSummaryRef(p.palletId(), p.code(), p.warehouseId(), p.binId(), p.status())).toList();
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
