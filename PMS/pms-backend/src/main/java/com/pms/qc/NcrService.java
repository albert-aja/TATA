package com.pms.qc;

import com.pms.inventory.LotQuery;
import com.pms.inventory.LotQuery.LotInfo;
import com.pms.inventory.LotStatusService;
import com.pms.item.ItemInfo;
import com.pms.item.ItemQuery;
import com.pms.platform.audit.AuditService;
import com.pms.platform.audit.AuditablePrincipal;
import com.pms.platform.events.ApprovalRequestedEvent;
import com.pms.platform.idempotency.Idempotency;
import com.pms.platform.numbering.NumberingService;
import com.pms.platform.scope.FactoryDirectory;
import com.pms.platform.scope.FactoryDirectory.FactoryRef;
import com.pms.platform.scope.ScopeContext;
import com.pms.platform.scope.ScopeGuard;
import com.pms.platform.web.BusinessRuleException;
import com.pms.platform.web.ConflictException;
import com.pms.platform.web.NotFoundException;
import com.pms.qc.QcDtos.AttachmentResponse;
import com.pms.qc.QcDtos.QcPage;
import com.pms.qc.QcPhase4bDtos.NcrCloseRequest;
import com.pms.qc.QcPhase4bDtos.NcrCreateRequest;
import com.pms.qc.QcPhase4bDtos.NcrDecisionRequest;
import com.pms.qc.QcPhase4bDtos.NcrDetail;
import com.pms.qc.QcPhase4bDtos.NcrReasonRequest;
import com.pms.qc.QcPhase4bDtos.NcrSummary;
import com.pms.qc.QcPhase4bDtos.NcrUpdateRequest;
import com.pms.qc.QcPhase4bDtos.ReworkCancelRequest;
import com.pms.qc.QcPhase4bDtos.ReworkCompleteRequest;
import com.pms.qc.QcPhase4bDtos.ReworkResponse;
import com.pms.qc.QcPhase4bDtos.ReworkStartRequest;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.HashMap;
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
class NcrService {

    private static final String VIEW = "QC_VIEW", MANAGE = "QC_NCR_MANAGE", APPROVE = "QC_NCR_APPROVE";

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;
    private final ItemQuery items;
    private final LotQuery lots;
    private final LotStatusService lotStatuses;
    private final FactoryDirectory factories;
    private final NumberingService numbering;
    private final ScopeGuard scope;
    private final AuditService audit;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    NcrService(JdbcTemplate jdbc, ItemQuery items, LotQuery lots, LotStatusService lotStatuses,
               FactoryDirectory factories, NumberingService numbering, ScopeGuard scope,
               AuditService audit, ApplicationEventPublisher events, Clock clock) {
        this.jdbc = jdbc;
        this.named = new NamedParameterJdbcTemplate(jdbc);
        this.items = items;
        this.lots = lots;
        this.lotStatuses = lotStatuses;
        this.factories = factories;
        this.numbering = numbering;
        this.scope = scope;
        this.audit = audit;
        this.events = events;
        this.clock = clock;
    }

    // ------------------------------------------------------------ NCR Queries
    @Transactional(readOnly = true)
    QcPage<NcrSummary> listNcrs(UUID factoryId, String status, String disposition, UUID inspectionId, int page, int size) {
        ScopeContext ctx = scope.current();
        Set<UUID> visible = ctx.factoryIds(VIEW);
        if (visible.isEmpty() || (factoryId != null && !visible.contains(factoryId))) {
            return new QcPage<>(List.of(), 0L);
        }
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(size, 200));

        StringBuilder where = new StringBuilder(" where n.factory_id in (:factoryIds)");
        MapSqlParameterSource params = new MapSqlParameterSource("factoryIds", factoryId != null ? List.of(factoryId) : visible);
        if (status != null && !status.isBlank()) {
            where.append(" and n.status = :status");
            params.addValue("status", status.trim().toUpperCase(Locale.ROOT));
        }
        if (disposition != null && !disposition.isBlank()) {
            where.append(" and n.disposition = :disposition");
            params.addValue("disposition", QcPhase4bValidation.normalizeDisposition(disposition));
        }
        if (inspectionId != null) {
            where.append(" and n.inspection_id = :inspectionId");
            params.addValue("inspectionId", inspectionId);
        }
        Long total = named.queryForObject("select count(*) from qc.ncr n" + where, params, Long.class);
        params.addValue("limit", safeSize);
        params.addValue("offset", safePage * safeSize);

        List<NcrRow> rows = named.query("""
                select n.id, n.no, n.factory_id, n.inspection_id, n.item_id, n.lot_id, n.lot_no,
                       n.qty, n.uom, n.title, n.disposition, n.status, n.created_at
                  from qc.ncr n""" + where + " order by n.created_at desc, n.no desc limit :limit offset :offset",
                params,
                (rs, n) -> new NcrRow(
                        rs.getObject("id", UUID.class),
                        rs.getString("no"),
                        rs.getObject("factory_id", UUID.class),
                        rs.getObject("inspection_id", UUID.class),
                        rs.getObject("item_id", UUID.class),
                        rs.getObject("lot_id", UUID.class),
                        rs.getString("lot_no"),
                        rs.getBigDecimal("qty"),
                        rs.getString("uom"),
                        rs.getString("title"),
                        rs.getString("disposition"),
                        rs.getString("status"),
                        rs.getTimestamp("created_at").toInstant()));

        Map<UUID, ItemInfo> itemCache = new HashMap<>();
        List<NcrSummary> summaries = rows.stream().map(r -> {
            ItemInfo item = itemCache.computeIfAbsent(r.itemId(), id -> items.find(id).orElse(null));
            return new NcrSummary(r.id(), r.no(), r.factoryId(), r.inspectionId(), r.itemId(),
                    item == null ? "?" : item.code(), item == null ? "?" : item.name(),
                    r.lotId(), r.lotNo(), r.qty(), r.uom(), r.title(), r.disposition(), r.status(), r.createdAt());
        }).toList();
        return new QcPage<>(summaries, total == null ? 0L : total);
    }

    @Transactional(readOnly = true)
    NcrDetail getNcr(UUID id) {
        NcrHeader h = loadHeader(id);
        if (!scope.current().can(VIEW, h.factoryId())) {
            throw new NotFoundException("NCR not found");
        }
        return loadDetail(h);
    }

    // ------------------------------------------------------------ NCR Commands
    NcrDetail create(NcrCreateRequest req, UUID commandId) {
        requireFactoryPerm(req.factoryId(), MANAGE);
        if (commandId != null) {
            Idempotency.lock(jdbc, "ncr-create", commandId);
            List<NcrHeader> existing = jdbc.query(selectHeaderSql() + " where command_id = ?", (rs, n) -> mapHeader(rs), commandId);
            if (!existing.isEmpty()) {
                NcrHeader e = existing.get(0);
                if (!Objects.equals(currentStaff(), e.createdBy()) || !e.factoryId().equals(req.factoryId())
                        || !e.itemId().equals(req.itemId())) {
                    throw new ConflictException("This Idempotency-Key was already used for a different NCR");
                }
                return loadDetail(e).asDuplicate();
            }
        }

        String disposition = QcPhase4bValidation.normalizeDisposition(req.disposition());
        ItemInfo item = items.find(req.itemId()).orElseThrow(() -> new BusinessRuleException("Item not found"));
        String lotNo = blankToNull(req.lotNo());
        if (req.lotId() != null) {
            LotInfo lot = lots.find(req.lotId()).orElseThrow(() -> new BusinessRuleException("Lot not found"));
            if (!lot.itemId().equals(item.id())) {
                throw new BusinessRuleException("Lot does not belong to item " + item.code());
            }
            lotNo = lot.lotNo();
        }
        if (req.inspectionId() != null) {
            List<UUID> inspFactories = jdbc.queryForList("select factory_id from qc.inspection where id = ?", UUID.class, req.inspectionId());
            if (inspFactories.isEmpty()) {
                throw new BusinessRuleException("Inspection not found");
            }
            if (!req.factoryId().equals(inspFactories.get(0))) {
                throw new BusinessRuleException("Inspection belongs to a different factory");
            }
        }

        FactoryRef factory = factories.find(req.factoryId()).orElseThrow(() -> new NotFoundException("Factory not found"));
        String no = numbering.next(factory.id(), factory.code(), "NCR", ZoneId.of(factory.timezone()));
        UUID id = UUID.randomUUID();
        UUID me = currentStaff();
        String uom = req.uom() == null || req.uom().isBlank() ? item.baseUom() : req.uom().trim().toUpperCase(Locale.ROOT);
        jdbc.update("""
                insert into qc.ncr(id, created_by, updated_by, no, factory_id, inspection_id, item_id, lot_id, lot_no,
                    qty, uom, title, description, disposition, status, command_id)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'OPEN', ?)""",
                id, me, me, no, req.factoryId(), req.inspectionId(), item.id(), req.lotId(), lotNo,
                req.qty(), uom, req.title().trim(), blankToNull(req.description()), disposition, commandId);

        NcrDetail detail = loadDetail(loadHeader(id));
        audit.record("QC_NCR_CREATED", "ncr", id, req.factoryId(), null, detail);
        return detail;
    }

    NcrDetail update(UUID id, NcrUpdateRequest req) {
        NcrHeader h = lockHeader(id);
        requireFactoryPerm(h.factoryId(), MANAGE);
        if (!"OPEN".equals(h.status())) {
            throw new ConflictException("Only OPEN NCRs can be edited (current: " + h.status() + ")");
        }
        String disposition = QcPhase4bValidation.normalizeDisposition(req.disposition());
        ItemInfo item = items.find(h.itemId()).orElseThrow(() -> new BusinessRuleException("Item not found"));
        String uom = req.uom() == null || req.uom().isBlank() ? item.baseUom() : req.uom().trim().toUpperCase(Locale.ROOT);
        UUID me = currentStaff();
        jdbc.update("""
                update qc.ncr
                   set qty = ?, uom = ?, title = ?, description = ?, disposition = ?,
                       updated_by = ?, updated_at = now(), version = version + 1
                 where id = ?""",
                req.qty(), uom, req.title().trim(), blankToNull(req.description()), disposition, me, id);
        NcrDetail after = loadDetail(loadHeader(id));
        audit.record("QC_NCR_UPDATED", "ncr", id, h.factoryId(), Map.of("status", h.status()), after);
        return after;
    }

    NcrDetail submit(UUID id) {
        NcrHeader h = lockHeader(id);
        requireFactoryPerm(h.factoryId(), MANAGE);
        if (!"OPEN".equals(h.status())) {
            throw new ConflictException("Only OPEN NCRs can be submitted (current: " + h.status() + ")");
        }
        UUID me = currentStaff();
        Instant now = clock.instant();
        jdbc.update("""
                update qc.ncr
                   set status = 'SUBMITTED', submitted_by = ?, submitted_at = ?, updated_by = ?, updated_at = now(), version = version + 1
                 where id = ?""", me, Timestamp.from(now), me, id);
        events.publishEvent(new ApprovalRequestedEvent("NCR", id, h.no(), h.factoryId(), APPROVE, me));
        NcrDetail after = loadDetail(loadHeader(id));
        audit.record("QC_NCR_SUBMITTED", "ncr", id, h.factoryId(), Map.of("status", h.status()), Map.of("status", "SUBMITTED"));
        return after;
    }

    NcrDetail approve(UUID id, NcrDecisionRequest req) {
        NcrHeader h = lockHeader(id);
        requireFactoryPerm(h.factoryId(), APPROVE);
        if (!"SUBMITTED".equals(h.status())) {
            throw new ConflictException("Only SUBMITTED NCRs can be approved (current: " + h.status() + ")");
        }
        UUID me = currentStaff();
        QcPhase4bValidation.requireDifferentActor(h.submittedBy(), me, "approve");
        String note = req == null ? null : blankToNull(req.note());
        Instant now = clock.instant();

        // Execute disposition effect atomically in the same transaction
        if ("USE_AS_IS".equals(h.disposition()) && h.lotId() != null) {
            lotStatuses.transitionStatus(h.lotId(), h.factoryId(), "AVAILABLE", "NCR", id, note);
        } else if ("SCRAP".equals(h.disposition()) && h.lotId() != null) {
            lotStatuses.transitionStatus(h.lotId(), h.factoryId(), "REJECTED", "NCR", id, note);
        } else if ("REWORK".equals(h.disposition())) {
            if (h.lotId() != null) {
                lotStatuses.transitionStatus(h.lotId(), h.factoryId(), "QUARANTINE", "NCR", id, note);
            }
            FactoryRef factory = factories.find(h.factoryId()).orElseThrow(() -> new NotFoundException("Factory not found"));
            String rwkNo = numbering.next(factory.id(), factory.code(), "RWK", ZoneId.of(factory.timezone()));
            jdbc.update("""
                    insert into qc.rework_request(id, created_by, updated_by, no, ncr_id, factory_id, item_id, lot_id, lot_no,
                        qty, uom, instructions, status)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'OPEN')""",
                    UUID.randomUUID(), me, me, rwkNo, id, h.factoryId(), h.itemId(), h.lotId(), h.lotNo(),
                    h.qty(), h.uom(), note != null ? note : h.description());
        }

        jdbc.update("""
                update qc.ncr
                   set status = 'APPROVED', approved_by = ?, decided_at = ?, decision_note = ?,
                       updated_by = ?, updated_at = now(), version = version + 1
                 where id = ?""", me, Timestamp.from(now), note, me, id);
        NcrDetail after = loadDetail(loadHeader(id));
        audit.record("QC_NCR_APPROVED", "ncr", id, h.factoryId(),
                Map.of("status", h.status()),
                Map.of("status", "APPROVED", "disposition", h.disposition()));
        return after;
    }

    NcrDetail reject(UUID id, NcrReasonRequest req) {
        NcrHeader h = lockHeader(id);
        requireFactoryPerm(h.factoryId(), APPROVE);
        if (!"SUBMITTED".equals(h.status())) {
            throw new ConflictException("Only SUBMITTED NCRs can be rejected (current: " + h.status() + ")");
        }
        UUID me = currentStaff();
        QcPhase4bValidation.requireDifferentActor(h.submittedBy(), me, "reject");
        Instant now = clock.instant();
        jdbc.update("""
                update qc.ncr
                   set status = 'OPEN', approved_by = ?, decided_at = ?, decision_note = ?,
                       updated_by = ?, updated_at = now(), version = version + 1
                 where id = ?""", me, Timestamp.from(now), req.reason().trim(), me, id);
        NcrDetail after = loadDetail(loadHeader(id));
        audit.record("QC_NCR_REJECTED", "ncr", id, h.factoryId(),
                Map.of("status", h.status()), Map.of("status", "OPEN", "reason", req.reason().trim()));
        return after;
    }

    NcrDetail close(UUID id, NcrCloseRequest req) {
        NcrHeader h = lockHeader(id);
        requireFactoryPerm(h.factoryId(), MANAGE);
        if (!"APPROVED".equals(h.status())) {
            throw new ConflictException("Only APPROVED NCRs can be closed (current: " + h.status() + ")");
        }
        if ("REWORK".equals(h.disposition())) {
            Integer unfinished = jdbc.queryForObject(
                    "select count(*) from qc.rework_request where ncr_id = ? and status in ('OPEN','IN_PROGRESS')",
                    Integer.class, id);
            if (unfinished != null && unfinished > 0) {
                throw new BusinessRuleException("REWORK_INCOMPLETE",
                        "Cannot close a REWORK NCR while rework request(s) remain OPEN or IN_PROGRESS");
            }
        }
        UUID me = currentStaff();
        Instant now = clock.instant();
        String note = req == null ? null : blankToNull(req.closureNote());
        jdbc.update("""
                update qc.ncr
                   set status = 'CLOSED', closed_by = ?, closed_at = ?, closure_note = ?,
                       updated_by = ?, updated_at = now(), version = version + 1
                 where id = ?""", me, Timestamp.from(now), note, me, id);
        NcrDetail after = loadDetail(loadHeader(id));
        audit.record("QC_NCR_CLOSED", "ncr", id, h.factoryId(), Map.of("status", h.status()), Map.of("status", "CLOSED"));
        return after;
    }

    NcrDetail cancel(UUID id, NcrReasonRequest req) {
        NcrHeader h = lockHeader(id);
        requireFactoryPerm(h.factoryId(), MANAGE);
        if (!"OPEN".equals(h.status()) && !"SUBMITTED".equals(h.status())) {
            throw new ConflictException("Only OPEN or SUBMITTED NCRs can be cancelled (current: " + h.status() + ")");
        }
        UUID me = currentStaff();
        jdbc.update("""
                update qc.ncr
                   set status = 'CANCELLED', closure_note = ?, updated_by = ?, updated_at = now(), version = version + 1
                 where id = ?""", req.reason().trim(), me, id);
        NcrDetail after = loadDetail(loadHeader(id));
        audit.record("QC_NCR_CANCELLED", "ncr", id, h.factoryId(),
                Map.of("status", h.status()), Map.of("status", "CANCELLED", "reason", req.reason().trim()));
        return after;
    }

    // ------------------------------------------------------------ Rework Queries & Commands
    @Transactional(readOnly = true)
    QcPage<ReworkResponse> listReworks(UUID factoryId, String status, UUID ncrId, int page, int size) {
        ScopeContext ctx = scope.current();
        Set<UUID> visible = ctx.factoryIds(VIEW);
        if (visible.isEmpty() || (factoryId != null && !visible.contains(factoryId))) {
            return new QcPage<>(List.of(), 0L);
        }
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(size, 200));

        StringBuilder where = new StringBuilder(" where r.factory_id in (:factoryIds)");
        MapSqlParameterSource params = new MapSqlParameterSource("factoryIds", factoryId != null ? List.of(factoryId) : visible);
        if (status != null && !status.isBlank()) {
            where.append(" and r.status = :status");
            params.addValue("status", status.trim().toUpperCase(Locale.ROOT));
        }
        if (ncrId != null) {
            where.append(" and r.ncr_id = :ncrId");
            params.addValue("ncrId", ncrId);
        }
        Long total = named.queryForObject("select count(*) from qc.rework_request r" + where, params, Long.class);
        params.addValue("limit", safeSize);
        params.addValue("offset", safePage * safeSize);

        List<ReworkResponse> list = named.query("""
                select r.id, r.no, r.ncr_id, n.no as ncr_no, r.factory_id, r.wo_id, r.item_id, r.lot_id, r.lot_no,
                       r.qty, r.uom, r.instructions, r.status, r.started_at, r.completed_at, r.completion_note, r.created_at
                  from qc.rework_request r
                  join qc.ncr n on n.id = r.ncr_id""" + where + " order by r.created_at desc limit :limit offset :offset",
                params, (rs, n) -> mapRework(rs));
        return new QcPage<>(list, total == null ? 0L : total);
    }

    ReworkResponse startRework(UUID id, ReworkStartRequest req) {
        ReworkRow r = lockRework(id);
        requireFactoryPerm(r.factoryId(), MANAGE);
        QcPhase4bValidation.requireReworkTransition(r.status(), "IN_PROGRESS");
        UUID me = currentStaff();
        Instant now = clock.instant();
        jdbc.update("""
                update qc.rework_request
                   set status = 'IN_PROGRESS', wo_id = coalesce(?, wo_id), started_at = ?,
                       updated_by = ?, updated_at = now(), version = version + 1
                 where id = ?""", req == null ? null : req.woId(), Timestamp.from(now), me, id);
        ReworkResponse after = loadRework(id);
        audit.record("QC_REWORK_STARTED", "rework_request", id, r.factoryId(), Map.of("status", r.status()), after);
        return after;
    }

    ReworkResponse completeRework(UUID id, ReworkCompleteRequest req) {
        ReworkRow r = lockRework(id);
        requireFactoryPerm(r.factoryId(), MANAGE);
        QcPhase4bValidation.requireReworkTransition(r.status(), "COMPLETED");
        UUID me = currentStaff();
        Instant now = clock.instant();
        String note = req == null ? null : blankToNull(req.completionNote());
        jdbc.update("""
                update qc.rework_request
                   set status = 'COMPLETED', completed_at = ?, completion_note = ?,
                       updated_by = ?, updated_at = now(), version = version + 1
                 where id = ?""", Timestamp.from(now), note, me, id);
        ReworkResponse after = loadRework(id);
        audit.record("QC_REWORK_COMPLETED", "rework_request", id, r.factoryId(), Map.of("status", r.status()), after);
        return after;
    }

    ReworkResponse cancelRework(UUID id, ReworkCancelRequest req) {
        ReworkRow r = lockRework(id);
        requireFactoryPerm(r.factoryId(), MANAGE);
        QcPhase4bValidation.requireReworkTransition(r.status(), "CANCELLED");
        UUID me = currentStaff();
        jdbc.update("""
                update qc.rework_request
                   set status = 'CANCELLED', completion_note = ?, updated_by = ?, updated_at = now(), version = version + 1
                 where id = ?""", req.reason().trim(), me, id);
        ReworkResponse after = loadRework(id);
        audit.record("QC_REWORK_CANCELLED", "rework_request", id, r.factoryId(), Map.of("status", r.status()), after);
        return after;
    }

    // ------------------------------------------------------------ Helpers
    @Transactional(readOnly = true)
    NcrHeader loadHeader(UUID id) {
        List<NcrHeader> rows = jdbc.query(selectHeaderSql() + " where id = ?", (rs, n) -> mapHeader(rs), id);
        if (rows.isEmpty()) {
            throw new NotFoundException("NCR not found");
        }
        return rows.get(0);
    }

    NcrHeader lockHeader(UUID id) {
        List<NcrHeader> rows = jdbc.query(selectHeaderSql() + " where id = ? for update", (rs, n) -> mapHeader(rs), id);
        if (rows.isEmpty()) {
            throw new NotFoundException("NCR not found");
        }
        return rows.get(0);
    }

    private static String selectHeaderSql() {
        return """
                select id, no, factory_id, inspection_id, item_id, lot_id, lot_no, qty, uom, title, description,
                       disposition, status, created_by, submitted_by, submitted_at, approved_by, decided_at,
                       decision_note, closed_by, closed_at, closure_note, created_at
                  from qc.ncr""";
    }

    private NcrDetail loadDetail(NcrHeader h) {
        ItemInfo item = items.find(h.itemId()).orElse(null);
        LotInfo lot = h.lotId() == null ? null : lots.find(h.lotId()).orElse(null);
        List<ReworkResponse> reworks = jdbc.query("""
                select r.id, r.no, r.ncr_id, n.no as ncr_no, r.factory_id, r.wo_id, r.item_id, r.lot_id, r.lot_no,
                       r.qty, r.uom, r.instructions, r.status, r.started_at, r.completed_at, r.completion_note, r.created_at
                  from qc.rework_request r
                  join qc.ncr n on n.id = r.ncr_id
                 where r.ncr_id = ? order by r.created_at asc""",
                (rs, n) -> mapRework(rs), h.id());
        List<AttachmentResponse> attachments = jdbc.query("""
                select id, owner_type, owner_id, file_name, content_type, size_bytes, sha256, captured_at, captured_by
                  from qc.attachment where owner_type = 'NCR' and owner_id = ? order by captured_at asc""",
                (rs, n) -> new AttachmentResponse(
                        rs.getObject("id", UUID.class), rs.getString("owner_type"), rs.getObject("owner_id", UUID.class),
                        rs.getString("file_name"), rs.getString("content_type"), rs.getLong("size_bytes"),
                        rs.getString("sha256"), rs.getTimestamp("captured_at").toInstant(),
                        rs.getObject("captured_by", UUID.class)),
                h.id());
        return new NcrDetail(
                h.id(), h.no(), h.factoryId(), h.inspectionId(),
                h.itemId(), item == null ? "?" : item.code(), item == null ? "?" : item.name(),
                h.lotId(), h.lotNo(), lot == null ? null : lot.status(),
                h.qty(), h.uom(), h.title(), h.description(), h.disposition(), h.status(),
                h.createdBy(), h.submittedBy(), h.submittedAt(), h.approvedBy(), h.decidedAt(), h.decisionNote(),
                h.closedBy(), h.closedAt(), h.closureNote(), h.createdAt(), false, reworks, attachments);
    }

    private ReworkRow lockRework(UUID id) {
        List<ReworkRow> rows = jdbc.query(
                "select id, factory_id, status from qc.rework_request where id = ? for update",
                (rs, n) -> new ReworkRow(rs.getObject("id", UUID.class), rs.getObject("factory_id", UUID.class), rs.getString("status")),
                id);
        if (rows.isEmpty()) {
            throw new NotFoundException("Rework request not found");
        }
        return rows.get(0);
    }

    private ReworkResponse loadRework(UUID id) {
        return jdbc.query("""
                select r.id, r.no, r.ncr_id, n.no as ncr_no, r.factory_id, r.wo_id, r.item_id, r.lot_id, r.lot_no,
                       r.qty, r.uom, r.instructions, r.status, r.started_at, r.completed_at, r.completion_note, r.created_at
                  from qc.rework_request r
                  join qc.ncr n on n.id = r.ncr_id
                 where r.id = ?""", (rs, n) -> mapRework(rs), id).get(0);
    }

    private ReworkResponse mapRework(ResultSet rs) throws SQLException {
        UUID itemId = rs.getObject("item_id", UUID.class);
        ItemInfo item = items.find(itemId).orElse(null);
        Timestamp st = rs.getTimestamp("started_at"), comp = rs.getTimestamp("completed_at");
        return new ReworkResponse(
                rs.getObject("id", UUID.class), rs.getString("no"), rs.getObject("ncr_id", UUID.class),
                rs.getString("ncr_no"), rs.getObject("factory_id", UUID.class), rs.getObject("wo_id", UUID.class),
                itemId, item == null ? "?" : item.code(), item == null ? "?" : item.name(),
                rs.getObject("lot_id", UUID.class), rs.getString("lot_no"),
                rs.getBigDecimal("qty"), rs.getString("uom"), rs.getString("instructions"),
                rs.getString("status"), st == null ? null : st.toInstant(), comp == null ? null : comp.toInstant(),
                rs.getString("completion_note"), rs.getTimestamp("created_at").toInstant());
    }

    void requireFactoryPerm(UUID factoryId, String perm) {
        ScopeContext ctx = scope.current();
        if (!ctx.can(VIEW, factoryId)) {
            throw new NotFoundException("NCR not found");
        }
        if (!ctx.can(perm, factoryId)) {
            throw new AccessDeniedException("Missing " + perm + " for this factory");
        }
    }

    private static NcrHeader mapHeader(ResultSet rs) throws SQLException {
        return new NcrHeader(
                rs.getObject("id", UUID.class), rs.getString("no"), rs.getObject("factory_id", UUID.class),
                rs.getObject("inspection_id", UUID.class), rs.getObject("item_id", UUID.class),
                rs.getObject("lot_id", UUID.class), rs.getString("lot_no"), rs.getBigDecimal("qty"), rs.getString("uom"),
                rs.getString("title"), rs.getString("description"), rs.getString("disposition"), rs.getString("status"),
                rs.getObject("created_by", UUID.class), rs.getObject("submitted_by", UUID.class), instant(rs.getTimestamp("submitted_at")),
                rs.getObject("approved_by", UUID.class), instant(rs.getTimestamp("decided_at")), rs.getString("decision_note"),
                rs.getObject("closed_by", UUID.class), instant(rs.getTimestamp("closed_at")), rs.getString("closure_note"),
                rs.getTimestamp("created_at").toInstant());
    }

    private static Instant instant(Timestamp t) {
        return t == null ? null : t.toInstant();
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

    record NcrHeader(UUID id, String no, UUID factoryId, UUID inspectionId, UUID itemId, UUID lotId, String lotNo,
                     BigDecimal qty, String uom, String title, String description, String disposition, String status,
                     UUID createdBy, UUID submittedBy, Instant submittedAt, UUID approvedBy, Instant decidedAt,
                     String decisionNote, UUID closedBy, Instant closedAt, String closureNote, Instant createdAt) { }

    private record NcrRow(UUID id, String no, UUID factoryId, UUID inspectionId, UUID itemId, UUID lotId, String lotNo,
                          BigDecimal qty, String uom, String title, String disposition, String status, Instant createdAt) { }

    private record ReworkRow(UUID id, UUID factoryId, String status) { }
}
