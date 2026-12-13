package com.pms.qc;

import com.pms.inventory.InventoryTraceQuery;
import com.pms.inventory.InventoryTraceQuery.LotRef;
import com.pms.inventory.InventoryTraceQuery.LotStockLocation;
import com.pms.inventory.InventoryTraceQuery.PalletDetail;
import com.pms.inventory.InventoryTraceQuery.PalletLine;
import com.pms.inventory.InventoryTraceQuery.PalletSummary;
import com.pms.inventory.InventoryTraceQuery.SerialRef;
import com.pms.inventory.LotStatusService;
import com.pms.item.ItemInfo;
import com.pms.item.ItemQuery;
import com.pms.platform.audit.AuditService;
import com.pms.platform.audit.AuditablePrincipal;
import com.pms.platform.idempotency.Idempotency;
import com.pms.platform.numbering.NumberingService;
import com.pms.platform.scope.FactoryDirectory;
import com.pms.platform.scope.FactoryDirectory.FactoryRef;
import com.pms.platform.scope.ScopeContext;
import com.pms.platform.scope.ScopeGuard;
import com.pms.platform.trace.ProductionGenealogyPort;
import com.pms.platform.trace.ProductionGenealogyPort.DownstreamWoLot;
import com.pms.platform.web.BusinessRuleException;
import com.pms.platform.web.ConflictException;
import com.pms.platform.web.NotFoundException;
import com.pms.qc.QcDtos.QcPage;
import com.pms.qc.QcPhase4bDtos.RecallCloseRequest;
import com.pms.qc.QcPhase4bDtos.RecallCreateRequest;
import com.pms.qc.QcPhase4bDtos.RecallDetail;
import com.pms.qc.QcPhase4bDtos.RecallFindingResponse;
import com.pms.qc.QcPhase4bDtos.RecallFindingUpdateRequest;
import com.pms.qc.QcPhase4bDtos.RecallLogResponse;
import com.pms.qc.QcPhase4bDtos.RecallQuarantineRequest;
import com.pms.qc.QcPhase4bDtos.RecallSubjectInput;
import com.pms.qc.QcPhase4bDtos.RecallSubjectResponse;
import com.pms.qc.QcPhase4bDtos.RecallSummary;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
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
class RecallService {

    private static final String VIEW = "QC_VIEW", MANAGE = "QC_RECALL_MANAGE", OVERRIDE = "QC_OVERRIDE";
    private static final UUID ORG_COUNTER_SCOPE = new UUID(0L, 0L);
    private static final int MAX_TRACE_HOPS = 5;

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;
    private final InventoryTraceQuery traces;
    private final ProductionGenealogyPort genealogy;
    private final LotStatusService lotStatuses;
    private final ItemQuery items;
    private final FactoryDirectory factories;
    private final NumberingService numbering;
    private final ScopeGuard scope;
    private final AuditService audit;
    private final Clock clock;

    RecallService(JdbcTemplate jdbc, InventoryTraceQuery traces, ProductionGenealogyPort genealogy,
                  LotStatusService lotStatuses, ItemQuery items, FactoryDirectory factories,
                  NumberingService numbering, ScopeGuard scope, AuditService audit, Clock clock) {
        this.jdbc = jdbc;
        this.named = new NamedParameterJdbcTemplate(jdbc);
        this.traces = traces;
        this.genealogy = genealogy;
        this.lotStatuses = lotStatuses;
        this.items = items;
        this.factories = factories;
        this.numbering = numbering;
        this.scope = scope;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    QcPage<RecallSummary> list(UUID factoryId, String status, int page, int size) {
        ScopeContext ctx = scope.current();
        Set<UUID> visible = ctx.factoryIds(VIEW);
        if (visible.isEmpty() && !ctx.isOrgWide(VIEW)) {
            return new QcPage<>(List.of(), 0L);
        }
        if (factoryId != null && !ctx.can(VIEW, factoryId)) {
            return new QcPage<>(List.of(), 0L);
        }
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(size, 200));

        StringBuilder where = new StringBuilder(" where 1 = 1");
        MapSqlParameterSource params = new MapSqlParameterSource();
        if (factoryId != null) {
            where.append(" and (r.factory_id = :fid or r.factory_id is null)");
            params.addValue("fid", factoryId);
        } else if (!visible.isEmpty()) {
            where.append(" and (r.factory_id in (:factoryIds) or r.factory_id is null)");
            params.addValue("factoryIds", visible);
        } else {
            where.append(" and r.factory_id is null");
        }
        if (status != null && !status.isBlank()) {
            where.append(" and r.status = :status");
            params.addValue("status", status.trim().toUpperCase(Locale.ROOT));
        }

        Long total = named.queryForObject("select count(*) from qc.recall r" + where, params, Long.class);
        params.addValue("limit", safeSize);
        params.addValue("offset", safePage * safeSize);

        List<RecallSummary> list = named.query("""
                select r.id, r.no, r.factory_id, r.status, r.severity, r.reason, r.opened_at, r.closed_at,
                       (select count(*) from qc.recall_subject s where s.recall_id = r.id) as subject_count,
                       (select count(*) from qc.recall_finding f where f.recall_id = r.id) as finding_count
                  from qc.recall r""" + where + " order by r.opened_at desc, r.no desc limit :limit offset :offset",
                params,
                (rs, n) -> {
                    Timestamp closed = rs.getTimestamp("closed_at");
                    return new RecallSummary(
                            rs.getObject("id", UUID.class), rs.getString("no"), rs.getObject("factory_id", UUID.class),
                            rs.getString("status"), rs.getString("severity"), rs.getString("reason"),
                            rs.getTimestamp("opened_at").toInstant(), closed == null ? null : closed.toInstant(),
                            rs.getInt("subject_count"), rs.getInt("finding_count"));
                });
        return new QcPage<>(list, total == null ? 0L : total);
    }

    @Transactional(readOnly = true)
    RecallDetail get(UUID id) {
        RecallHeader h = loadHeader(id);
        requireVisible(h.factoryId());
        return loadDetail(h);
    }

    RecallDetail create(RecallCreateRequest req, UUID commandId) {
        requireManage(req.factoryId());
        if (commandId != null) {
            Idempotency.lock(jdbc, "recall-create", commandId);
            List<RecallHeader> existing = jdbc.query(selectHeaderSql() + " where command_id = ?", (rs, n) -> mapHeader(rs), commandId);
            if (!existing.isEmpty()) {
                RecallHeader e = existing.get(0);
                if (!Objects.equals(currentStaff(), e.openedBy()) || !Objects.equals(req.factoryId(), e.factoryId())
                        || !e.reason().equals(req.reason().trim())) {
                    throw new ConflictException("This Idempotency-Key was already used for a different recall");
                }
                return loadDetail(e).asDuplicate();
            }
        }
        String severity = QcPhase4bValidation.normalizeSeverity(req.severity());
        String no;
        if (req.factoryId() != null) {
            FactoryRef factory = factories.find(req.factoryId()).orElseThrow(() -> new NotFoundException("Factory not found"));
            no = numbering.next(factory.id(), factory.code(), "RCL", ZoneId.of(factory.timezone()));
        } else {
            no = numbering.next(ORG_COUNTER_SCOPE, "ORG", "RCL", ZoneOffset.UTC);
        }

        UUID id = UUID.randomUUID();
        UUID me = currentStaff();
        Instant now = clock.instant();
        jdbc.update("""
                insert into qc.recall(id, created_by, updated_by, no, factory_id, status, severity, reason,
                    scope_description, opened_by, opened_at, command_id)
                values (?, ?, ?, ?, ?, 'OPEN', ?, ?, ?, ?, ?, ?)""",
                id, me, me, no, req.factoryId(), severity, req.reason().trim(),
                blankToNull(req.scopeDescription()), me, Timestamp.from(now), commandId);
        appendLog(id, me, "OPENED", req.reason().trim());

        if (req.subjects() != null) {
            for (RecallSubjectInput s : req.subjects()) {
                insertSubject(id, req.factoryId(), s);
            }
        }
        if (Boolean.TRUE.equals(req.runTrace()) && req.subjects() != null && !req.subjects().isEmpty()) {
            runTraceInternal(id, req.factoryId(), me);
        }
        RecallDetail detail = loadDetail(loadHeader(id));
        audit.record("QC_RECALL_OPENED", "recall", id, req.factoryId(), null, detail);
        return detail;
    }

    RecallDetail addSubject(UUID id, RecallSubjectInput input) {
        RecallHeader h = lockHeader(id);
        requireManage(h.factoryId());
        if ("CLOSED".equals(h.status())) {
            throw new ConflictException("Cannot add subjects to a CLOSED recall");
        }
        String ref = insertSubject(id, h.factoryId(), input);
        UUID me = currentStaff();
        appendLog(id, me, "SUBJECT_ADDED", input.subjectType().toUpperCase(Locale.ROOT) + " " + ref);
        audit.record("QC_RECALL_SUBJECT_ADDED", "recall", id, h.factoryId(), null, Map.of("ref", ref));
        return loadDetail(loadHeader(id));
    }

    RecallDetail trace(UUID id) {
        RecallHeader h = lockHeader(id);
        requireManage(h.factoryId());
        if ("CLOSED".equals(h.status())) {
            throw new ConflictException("Cannot trace a CLOSED recall");
        }
        UUID me = currentStaff();
        int count = runTraceInternal(id, h.factoryId(), me);
        audit.record("QC_RECALL_TRACED", "recall", id, h.factoryId(), null, Map.of("findings", count));
        return loadDetail(loadHeader(id));
    }

    RecallDetail quarantine(UUID id, RecallQuarantineRequest req) {
        RecallHeader h = lockHeader(id);
        requireManage(h.factoryId());
        if ("CLOSED".equals(h.status())) {
            throw new ConflictException("Cannot quarantine stock on a CLOSED recall");
        }
        String reason = req != null && req.reason() != null && !req.reason().isBlank()
                ? req.reason().trim() : "Recall " + h.no() + ": " + h.reason();

        Set<UUID> affectedLots = collectAffectedLots(id, h.factoryId());
        for (UUID lotId : affectedLots) {
            lotStatuses.transitionStatus(lotId, h.factoryId(), "QUARANTINE", "RECALL", id, reason);
        }
        if (!affectedLots.isEmpty()) {
            named.update("""
                    update qc.recall_finding
                       set status = 'QUARANTINED', action_doc_type = 'RECALL', action_doc_id = :recallId,
                           note = coalesce(note, :reason), updated_at = now()
                     where recall_id = :recallId and lot_id in (:lotIds) and status = 'FOUND'""",
                    new MapSqlParameterSource("recallId", id).addValue("lotIds", affectedLots).addValue("reason", reason));
        }

        UUID me = currentStaff();
        if ("OPEN".equals(h.status())) {
            jdbc.update("update qc.recall set status = 'ACTION_IN_PROGRESS', updated_by = ?, updated_at = now(), version = version + 1 where id = ?",
                    me, id);
        }
        appendLog(id, me, "QUARANTINED", "Quarantined " + affectedLots.size() + " lot(s): " + reason);
        audit.record("QC_RECALL_QUARANTINED", "recall", id, h.factoryId(), null, Map.of("lotCount", affectedLots.size()));
        return loadDetail(loadHeader(id));
    }

    RecallDetail updateFinding(UUID recallId, UUID findingId, RecallFindingUpdateRequest req) {
        RecallHeader h = lockHeader(recallId);
        requireManage(h.factoryId());
        if ("CLOSED".equals(h.status())) {
            throw new ConflictException("Cannot update findings on a CLOSED recall");
        }
        String nextStatus = QcPhase4bValidation.normalizeFindingStatus(req.status());
        int updated = jdbc.update("""
                update qc.recall_finding
                   set status = ?, action_doc_type = coalesce(?, action_doc_type),
                       action_doc_id = coalesce(?, action_doc_id), note = coalesce(?, note), updated_at = now()
                 where id = ? and recall_id = ?""",
                nextStatus, blankToNull(req.actionDocType()), req.actionDocId(), blankToNull(req.note()), findingId, recallId);
        if (updated == 0) {
            throw new NotFoundException("Recall finding not found");
        }
        UUID me = currentStaff();
        appendLog(recallId, me, "FINDING_UPDATED", "Finding " + findingId + " -> " + nextStatus);
        return loadDetail(loadHeader(recallId));
    }

    RecallDetail close(UUID id, RecallCloseRequest req) {
        RecallHeader h = lockHeader(id);
        requireManage(h.factoryId());
        if ("CLOSED".equals(h.status())) {
            throw new ConflictException("Recall " + h.no() + " is already CLOSED");
        }
        Integer openFindings = jdbc.queryForObject(
                "select count(*) from qc.recall_finding where recall_id = ? and status = 'FOUND'",
                Integer.class, id);
        if (openFindings != null && openFindings > 0) {
            if (!Boolean.TRUE.equals(req.force())) {
                throw new BusinessRuleException("RECALL_FINDINGS_OPEN",
                        "Cannot close recall while " + openFindings + " finding(s) remain in FOUND status");
            }
            if (h.factoryId() != null && !scope.current().can(OVERRIDE, h.factoryId())
                    || (h.factoryId() == null && !scope.current().isOrgWide(OVERRIDE))) {
                throw new AccessDeniedException("Missing " + OVERRIDE + " to force-close recall with FOUND findings");
            }
        }
        UUID me = currentStaff();
        Instant now = clock.instant();
        jdbc.update("""
                update qc.recall
                   set status = 'CLOSED', closed_by = ?, closed_at = ?, closure_note = ?,
                       updated_by = ?, updated_at = now(), version = version + 1
                 where id = ?""", me, Timestamp.from(now), req.closureNote().trim(), me, id);
        appendLog(id, me, "CLOSED", req.closureNote().trim());
        audit.record("QC_RECALL_CLOSED", "recall", id, h.factoryId(), Map.of("status", h.status()), Map.of("status", "CLOSED"));
        return loadDetail(loadHeader(id));
    }

    // ------------------------------------------------------------ Trace helpers
    private String insertSubject(UUID recallId, UUID recallFactoryId, RecallSubjectInput input) {
        String type = QcPhase4bValidation.normalizeRecallSubjectType(input.subjectType());
        Set<UUID> visible = visibleTraceFactories(recallFactoryId);
        String ref;
        switch (type) {
            case "LOT" -> {
                LotRef lot = traces.findLotById(input.subjectId())
                        .orElseThrow(() -> new BusinessRuleException("Lot not found"));
                ref = lot.lotNo();
            }
            case "SERIAL" -> {
                SerialRef serial = traces.findSerialById(input.subjectId())
                        .orElseThrow(() -> new BusinessRuleException("Serial unit not found"));
                if (recallFactoryId != null && !recallFactoryId.equals(serial.factoryId())) {
                    throw new BusinessRuleException("Serial unit belongs to a different factory");
                }
                ref = serial.serialNo();
            }
            case "PALLET" -> {
                PalletDetail pallet = traces.findPalletById(input.subjectId(), visible)
                        .orElseThrow(() -> new BusinessRuleException("Pallet not found in visible factories"));
                ref = pallet.summary().code();
            }
            default -> throw new BusinessRuleException("Unsupported subjectType: " + type);
        }
        jdbc.update("""
                insert into qc.recall_subject(id, recall_id, subject_type, subject_id, subject_ref)
                values (?, ?, ?, ?, ?) on conflict (recall_id, subject_type, subject_id) do nothing""",
                UUID.randomUUID(), recallId, type, input.subjectId(), ref);
        return ref;
    }

    private int runTraceInternal(UUID recallId, UUID recallFactoryId, UUID actorId) {
        Set<UUID> visible = visibleTraceFactories(recallFactoryId);
        List<RecallSubjectResponse> subjects = loadSubjects(recallId);
        Set<UUID> visitedLots = new LinkedHashSet<>();

        for (RecallSubjectResponse s : subjects) {
            switch (s.subjectType()) {
                case "LOT" -> visitedLots.add(s.subjectId());
                case "SERIAL" -> traces.findSerialById(s.subjectId()).ifPresent(ser -> {
                    if (ser.lotId() != null) {
                        visitedLots.add(ser.lotId());
                    } else if (ser.warehouseId() != null && visible.contains(ser.factoryId())) {
                        upsertFinding(recallId, ser.factoryId(), "WAREHOUSE", ser.warehouseId(),
                                ser.serialNo(), ser.itemId(), null, null, BigDecimal.ONE);
                    }
                });
                case "PALLET" -> traces.findPalletById(s.subjectId(), visible).ifPresent(pd -> {
                    PalletSummary sum = pd.summary();
                    for (PalletLine pl : pd.contents()) {
                        upsertFinding(recallId, sum.factoryId(), "PALLET", sum.palletId(), sum.code(),
                                pl.itemId(), pl.lotId(), pl.lotNo(), pl.qty());
                        if (pl.lotId() != null) {
                            visitedLots.add(pl.lotId());
                        }
                    }
                });
                default -> { }
            }
        }

        // Multi-hop forward trace across work order issues/consumptions -> output lots
        Set<UUID> frontier = new HashSet<>(visitedLots);
        for (int hop = 0; hop < MAX_TRACE_HOPS && !frontier.isEmpty(); hop++) {
            List<DownstreamWoLot> downstream = genealogy.traceDownstreamFromLots(frontier, visible);
            Set<UUID> nextFrontier = new HashSet<>();
            for (DownstreamWoLot dw : downstream) {
                upsertFinding(recallId, dw.factoryId(), "WO", dw.woId(), dw.woNo(),
                        dw.outputItemId(), dw.outputLotId(), dw.outputLotNo(), dw.outputQty());
                if (dw.outputLotId() != null && visitedLots.add(dw.outputLotId())) {
                    nextFrontier.add(dw.outputLotId());
                }
            }
            frontier = nextFrontier;
        }

        if (!visitedLots.isEmpty()) {
            for (LotStockLocation loc : traces.findLotStockLocations(visitedLots, visible)) {
                upsertFinding(recallId, loc.factoryId(), "WAREHOUSE", loc.warehouseId(),
                        loc.inventoryClass(), loc.itemId(), loc.lotId(), loc.lotNo(), loc.qtyOnHand());
            }
            Map<UUID, List<PalletSummary>> palletsByLot = traces.palletsForLots(visitedLots, visible);
            for (Map.Entry<UUID, List<PalletSummary>> entry : palletsByLot.entrySet()) {
                LotRef lot = traces.findLotById(entry.getKey()).orElse(null);
                if (lot == null) continue;
                for (PalletSummary p : entry.getValue()) {
                    upsertFinding(recallId, p.factoryId(), "PALLET", p.palletId(), p.code(),
                            lot.itemId(), lot.id(), lot.lotNo(), BigDecimal.ZERO);
                }
            }
        }

        Integer totalFindings = jdbc.queryForObject("select count(*) from qc.recall_finding where recall_id = ?", Integer.class, recallId);
        int count = totalFindings == null ? 0 : totalFindings;
        appendLog(recallId, actorId, "TRACED", "Traced " + visitedLots.size() + " lot(s) into " + count + " finding(s)");
        return count;
    }

    private void upsertFinding(UUID recallId, UUID factoryId, String locationType, UUID locationId,
                               String locationRef, UUID itemId, UUID lotId, String lotNo, BigDecimal qty) {
        jdbc.update("""
                insert into qc.recall_finding(id, recall_id, factory_id, location_type, location_id, location_ref,
                    item_id, lot_id, lot_no, qty, status)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'FOUND')
                on conflict (recall_id, location_type, location_id, item_id, coalesce(lot_id, '00000000-0000-0000-0000-000000000000'::uuid))
                do update set qty = excluded.qty, location_ref = excluded.location_ref, updated_at = now()""",
                UUID.randomUUID(), recallId, factoryId, locationType, locationId, locationRef,
                itemId, lotId, lotNo, qty == null ? BigDecimal.ZERO : qty);
    }

    private Set<UUID> collectAffectedLots(UUID recallId, UUID recallFactoryId) {
        Set<UUID> lotIds = new LinkedHashSet<>();
        Set<UUID> visible = visibleTraceFactories(recallFactoryId);
        for (RecallSubjectResponse s : loadSubjects(recallId)) {
            switch (s.subjectType()) {
                case "LOT" -> lotIds.add(s.subjectId());
                case "SERIAL" -> traces.findSerialById(s.subjectId()).ifPresent(ser -> {
                    if (ser.lotId() != null) lotIds.add(ser.lotId());
                });
                case "PALLET" -> traces.findPalletById(s.subjectId(), visible).ifPresent(pd ->
                        pd.contents().stream().map(PalletLine::lotId).filter(Objects::nonNull).forEach(lotIds::add));
                default -> { }
            }
        }
        jdbc.queryForList("select distinct lot_id from qc.recall_finding where recall_id = ? and lot_id is not null",
                UUID.class, recallId).forEach(lotIds::add);
        return lotIds;
    }

    private Set<UUID> visibleTraceFactories(UUID recallFactoryId) {
        if (recallFactoryId != null) {
            return Set.of(recallFactoryId);
        }
        return scope.current().factoryIds(VIEW);
    }

    private void appendLog(UUID recallId, UUID actorId, String event, String note) {
        jdbc.update("insert into qc.recall_log(id, recall_id, at, actor_id, event, note) values (?, ?, ?, ?, ?, ?)",
                UUID.randomUUID(), recallId, Timestamp.from(clock.instant()), actorId, event, note);
    }

    private RecallHeader loadHeader(UUID id) {
        List<RecallHeader> rows = jdbc.query(selectHeaderSql() + " where id = ?", (rs, n) -> mapHeader(rs), id);
        if (rows.isEmpty()) {
            throw new NotFoundException("Recall not found");
        }
        return rows.get(0);
    }

    private RecallHeader lockHeader(UUID id) {
        List<RecallHeader> rows = jdbc.query(selectHeaderSql() + " where id = ? for update", (rs, n) -> mapHeader(rs), id);
        if (rows.isEmpty()) {
            throw new NotFoundException("Recall not found");
        }
        return rows.get(0);
    }

    private static String selectHeaderSql() {
        return """
                select id, no, factory_id, status, severity, reason, scope_description,
                       opened_by, opened_at, closed_by, closed_at, closure_note
                  from qc.recall""";
    }

    private RecallDetail loadDetail(RecallHeader h) {
        List<RecallSubjectResponse> subjects = loadSubjects(h.id());
        List<RecallFindingRow> findingRows = jdbc.query("""
                select id, factory_id, location_type, location_id, location_ref, item_id, lot_id, lot_no,
                       qty, status, action_doc_type, action_doc_id, note, updated_at
                  from qc.recall_finding where recall_id = ? order by location_type, location_ref""",
                (rs, n) -> new RecallFindingRow(
                        rs.getObject("id", UUID.class), rs.getObject("factory_id", UUID.class),
                        rs.getString("location_type"), rs.getObject("location_id", UUID.class),
                        rs.getString("location_ref"), rs.getObject("item_id", UUID.class),
                        rs.getObject("lot_id", UUID.class), rs.getString("lot_no"),
                        rs.getBigDecimal("qty"), rs.getString("status"),
                        rs.getString("action_doc_type"), rs.getObject("action_doc_id", UUID.class),
                        rs.getString("note"), rs.getTimestamp("updated_at").toInstant()),
                h.id());
        Map<UUID, ItemInfo> itemCache = new HashMap<>();
        List<RecallFindingResponse> findings = findingRows.stream().map(f -> {
            ItemInfo item = itemCache.computeIfAbsent(f.itemId(), id -> items.find(id).orElse(null));
            return new RecallFindingResponse(f.id(), f.factoryId(), f.locationType(), f.locationId(), f.locationRef(),
                    f.itemId(), item == null ? "?" : item.code(), item == null ? "?" : item.name(),
                    f.lotId(), f.lotNo(), f.qty(), f.status(), f.actionDocType(), f.actionDocId(), f.note(), f.updatedAt());
        }).toList();
        List<RecallLogResponse> logs = jdbc.query(
                "select id, at, actor_id, event, note from qc.recall_log where recall_id = ? order by at asc",
                (rs, n) -> new RecallLogResponse(rs.getObject("id", UUID.class), rs.getTimestamp("at").toInstant(),
                        rs.getObject("actor_id", UUID.class), rs.getString("event"), rs.getString("note")),
                h.id());
        return new RecallDetail(h.id(), h.no(), h.factoryId(), h.status(), h.severity(), h.reason(), h.scopeDescription(),
                h.openedBy(), h.openedAt(), h.closedBy(), h.closedAt(), h.closureNote(), false, subjects, findings, logs);
    }

    private List<RecallSubjectResponse> loadSubjects(UUID recallId) {
        return jdbc.query(
                "select id, subject_type, subject_id, subject_ref from qc.recall_subject where recall_id = ? order by subject_type, subject_ref",
                (rs, n) -> new RecallSubjectResponse(rs.getObject("id", UUID.class), rs.getString("subject_type"),
                        rs.getObject("subject_id", UUID.class), rs.getString("subject_ref")),
                recallId);
    }

    private void requireVisible(UUID factoryId) {
        ScopeContext ctx = scope.current();
        if (factoryId == null) {
            if (ctx.factoryIds(VIEW).isEmpty() && !ctx.isOrgWide(VIEW)) {
                throw new NotFoundException("Recall not found");
            }
        } else if (!ctx.can(VIEW, factoryId)) {
            throw new NotFoundException("Recall not found");
        }
    }

    private void requireManage(UUID factoryId) {
        ScopeContext ctx = scope.current();
        if (factoryId == null) {
            if (!ctx.isOrgWide(MANAGE)) {
                throw new AccessDeniedException("Organization-wide QC_RECALL_MANAGE is required for org-wide recalls");
            }
        } else {
            if (!ctx.can(VIEW, factoryId)) {
                throw new NotFoundException("Recall not found");
            }
            if (!ctx.can(MANAGE, factoryId)) {
                throw new AccessDeniedException("Missing " + MANAGE + " for this factory");
            }
        }
    }

    private static RecallHeader mapHeader(ResultSet rs) throws SQLException {
        Timestamp closed = rs.getTimestamp("closed_at");
        return new RecallHeader(
                rs.getObject("id", UUID.class), rs.getString("no"), rs.getObject("factory_id", UUID.class),
                rs.getString("status"), rs.getString("severity"), rs.getString("reason"),
                rs.getString("scope_description"), rs.getObject("opened_by", UUID.class),
                rs.getTimestamp("opened_at").toInstant(), rs.getObject("closed_by", UUID.class),
                closed == null ? null : closed.toInstant(), rs.getString("closure_note"));
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static UUID currentStaff() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof AuditablePrincipal p) {
            return p.auditId();
        }
        throw new AccessDeniedException("Not authenticated");
    }

    private record RecallHeader(UUID id, String no, UUID factoryId, String status, String severity, String reason,
                                String scopeDescription, UUID openedBy, Instant openedAt, UUID closedBy,
                                Instant closedAt, String closureNote) { }

    private record RecallFindingRow(UUID id, UUID factoryId, String locationType, UUID locationId, String locationRef,
                                    UUID itemId, UUID lotId, String lotNo, BigDecimal qty, String status,
                                    String actionDocType, UUID actionDocId, String note, Instant updatedAt) { }
}
