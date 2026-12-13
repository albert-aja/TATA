package com.pms.qc;

import com.pms.inventory.LotQuery;
import com.pms.inventory.LotQuery.LotInfo;
import com.pms.inventory.LotStatusService;
import com.pms.item.ItemInfo;
import com.pms.item.ItemQuery;
import com.pms.platform.audit.AuditService;
import com.pms.platform.audit.AuditablePrincipal;
import com.pms.platform.events.QcInspectionCompletedEvent;
import com.pms.platform.idempotency.Idempotency;
import com.pms.platform.numbering.NumberingService;
import com.pms.platform.scope.FactoryDirectory;
import com.pms.platform.scope.FactoryDirectory.FactoryRef;
import com.pms.platform.scope.ScopeContext;
import com.pms.platform.scope.ScopeGuard;
import com.pms.platform.web.BusinessRuleException;
import com.pms.platform.web.ConflictException;
import com.pms.platform.web.NotFoundException;
import com.pms.qc.InspectionPlanService.ActivePlan;
import com.pms.qc.QcDtos.AttachmentResponse;
import com.pms.qc.QcDtos.DefectCreateRequest;
import com.pms.qc.QcDtos.DefectResponse;
import com.pms.qc.QcDtos.InspectionChecklistEntry;
import com.pms.qc.QcDtos.InspectionCompleteRequest;
import com.pms.qc.QcDtos.InspectionCreateRequest;
import com.pms.qc.QcDtos.InspectionDetail;
import com.pms.qc.QcDtos.InspectionResultUpsertItem;
import com.pms.qc.QcDtos.InspectionResultsUpsertRequest;
import com.pms.qc.QcDtos.InspectionSummary;
import com.pms.qc.QcDtos.QcPage;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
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
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
class InspectionService {

    private static final String VIEW = "QC_VIEW", INSPECT = "QC_INSPECT", OVERRIDE = "QC_OVERRIDE";
    private static final Set<String> SUBJECT_TYPES = Set.of("RECEIPT_LINE", "WO_OPERATION", "WO_OUTPUT", "PALLET", "LOT");

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;
    private final InspectionPlanService plans;
    private final ItemQuery items;
    private final LotQuery lots;
    private final LotStatusService lotStatuses;
    private final FactoryDirectory factories;
    private final NumberingService numbering;
    private final ScopeGuard scope;
    private final AuditService audit;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    InspectionService(JdbcTemplate jdbc, InspectionPlanService plans, ItemQuery items, LotQuery lots,
                      LotStatusService lotStatuses, FactoryDirectory factories, NumberingService numbering,
                      ScopeGuard scope, AuditService audit, ApplicationEventPublisher events, Clock clock) {
        this.jdbc = jdbc;
        this.named = new NamedParameterJdbcTemplate(jdbc);
        this.plans = plans;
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

    @Transactional(readOnly = true)
    QcPage<InspectionSummary> list(UUID factoryId, String type, String status, UUID lotId,
                                   String subjectType, UUID subjectId, int page, int size) {
        ScopeContext ctx = scope.current();
        Set<UUID> visibleFactories = ctx.factoryIds(VIEW);
        if (visibleFactories.isEmpty()) {
            return new QcPage<>(List.of(), 0L);
        }
        if (factoryId != null && !visibleFactories.contains(factoryId)) {
            return new QcPage<>(List.of(), 0L);
        }
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(size, 200));

        StringBuilder where = new StringBuilder(" where i.factory_id in (:factoryIds)");
        MapSqlParameterSource params = new MapSqlParameterSource("factoryIds",
                factoryId != null ? List.of(factoryId) : visibleFactories);
        if (type != null && !type.isBlank()) {
            where.append(" and i.inspection_type = :type");
            params.addValue("type", normalizeType(type));
        }
        if (status != null && !status.isBlank()) {
            where.append(" and i.status = :status");
            params.addValue("status", status.trim().toUpperCase(Locale.ROOT));
        }
        if (lotId != null) {
            where.append(" and i.lot_id = :lotId");
            params.addValue("lotId", lotId);
        }
        if (subjectType != null && !subjectType.isBlank()) {
            where.append(" and i.subject_type = :subjectType");
            params.addValue("subjectType", normalizeSubjectType(subjectType));
        }
        if (subjectId != null) {
            where.append(" and i.subject_id = :subjectId");
            params.addValue("subjectId", subjectId);
        }

        Long total = named.queryForObject("select count(*) from qc.inspection i" + where, params, Long.class);
        params.addValue("limit", safeSize);
        params.addValue("offset", safePage * safeSize);

        List<InspectionRow> rows = named.query("""
                select i.id, i.no, i.factory_id, i.inspection_type, i.subject_type, i.subject_id,
                       i.item_id, i.lot_id, i.lot_no, i.status, i.plan_code, i.plan_version,
                       i.started_at, i.completed_at
                  from qc.inspection i""" + where + " order by i.created_at desc, i.no desc limit :limit offset :offset",
                params,
                (rs, n) -> {
                    Timestamp comp = rs.getTimestamp("completed_at");
                    return new InspectionRow(
                            rs.getObject("id", UUID.class),
                            rs.getString("no"),
                            rs.getObject("factory_id", UUID.class),
                            rs.getString("inspection_type"),
                            rs.getString("subject_type"),
                            rs.getObject("subject_id", UUID.class),
                            rs.getObject("item_id", UUID.class),
                            rs.getObject("lot_id", UUID.class),
                            rs.getString("lot_no"),
                            rs.getString("status"),
                            rs.getString("plan_code"),
                            rs.getInt("plan_version"),
                            rs.getTimestamp("started_at").toInstant(),
                            comp == null ? null : comp.toInstant());
                });

        Map<UUID, ItemInfo> itemCache = new HashMap<>();
        List<InspectionSummary> summaries = rows.stream().map(r -> {
            ItemInfo item = itemCache.computeIfAbsent(r.itemId(), id -> items.find(id).orElse(null));
            return new InspectionSummary(r.id(), r.no(), r.factoryId(), r.inspectionType(),
                    r.subjectType(), r.subjectId(), r.itemId(),
                    item == null ? "?" : item.code(), item == null ? "?" : item.name(),
                    r.lotId(), r.lotNo(), r.status(), r.planCode(), r.planVersion(),
                    r.startedAt(), r.completedAt());
        }).toList();
        return new QcPage<>(summaries, total == null ? 0L : total);
    }

    @Transactional(readOnly = true)
    InspectionDetail get(UUID id) {
        InspectionHeader h = loadHeader(id);
        requireVisible(h.factoryId());
        return loadDetail(h);
    }

    /** Called by procurement goods-receipt posting inside the posting transaction. */
    @Transactional(propagation = Propagation.MANDATORY)
    UUID createSystemIncomingInspection(UUID factoryId, UUID receiptLineId, UUID itemId, UUID lotId,
                                        String lotNo, BigDecimal qty, String uom) {
        ItemInfo item = items.find(itemId).orElseThrow(() -> new BusinessRuleException("Item not found"));
        ActivePlan plan = plans.resolveActivePlan("INCOMING", itemId, item.categoryId())
                .orElseThrow(() -> new BusinessRuleException("No active INCOMING QC plan found for " + item.code()));
        FactoryRef factory = factories.find(factoryId).orElseThrow(() -> new NotFoundException("Factory not found"));
        String no = numbering.next(factory.id(), factory.code(), "QC", ZoneId.of(factory.timezone()));
        UUID id = UUID.randomUUID();
        UUID me = currentStaffOrNull();
        Instant now = clock.instant();
        jdbc.update("""
                insert into qc.inspection(id, created_by, updated_by, no, plan_id, plan_code, plan_version,
                    inspection_type, factory_id, subject_type, subject_id, item_id, lot_id, lot_no,
                    sample_qty, uom, status, started_at)
                values (?, ?, ?, ?, ?, ?, ?, 'INCOMING', ?, 'RECEIPT_LINE', ?, ?, ?, ?, ?, ?, 'OPEN', ?)""",
                id, me, me, no, plan.id(), plan.code(), plan.planVersion(), factoryId,
                receiptLineId, itemId, lotId, lotNo, qty, uom, Timestamp.from(now));
        audit.record("QC_INSPECTION_OPENED", "qc_inspection", id, factoryId, null,
                Map.of("no", no, "type", "INCOMING", "subjectType", "RECEIPT_LINE", "subjectId", receiptLineId, "lotId", lotId));
        return id;
    }

    InspectionDetail create(InspectionCreateRequest req, UUID commandId) {
        requireFactoryInspect(req.factoryId());
        if (commandId != null) {
            Idempotency.lock(jdbc, "qc-create", commandId);
            List<InspectionHeader> existing = jdbc.query(
                    "select id, no, plan_id, plan_code, plan_version, inspection_type, factory_id, subject_type, subject_id, "
                            + "item_id, lot_id, lot_no, sample_qty, uom, status, inspector_id, started_at, completed_at, decision_note, "
                            + "created_by, complete_command_id from qc.inspection where command_id = ?",
                    (rs, n) -> mapHeader(rs), commandId);
            if (!existing.isEmpty()) {
                InspectionHeader e = existing.get(0);
                if (!Objects.equals(currentStaff(), e.createdBy())
                        || !e.factoryId().equals(req.factoryId())
                        || !e.subjectId().equals(req.subjectId())
                        || !e.itemId().equals(req.itemId())) {
                    throw new ConflictException("This Idempotency-Key was already used for a different inspection");
                }
                return loadDetail(e).asDuplicate();
            }
        }

        String type = normalizeType(req.inspectionType());
        String subjectType = normalizeSubjectType(req.subjectType());
        ItemInfo item = items.find(req.itemId()).orElseThrow(() -> new BusinessRuleException("Item not found"));
        String lotNo = blankToNull(req.lotNo());
        if (req.lotId() != null) {
            LotInfo lot = lots.find(req.lotId()).orElseThrow(() -> new BusinessRuleException("Lot not found"));
            if (!lot.itemId().equals(item.id())) {
                throw new BusinessRuleException("Lot does not belong to item " + item.code());
            }
            lotNo = lot.lotNo();
        }
        ActivePlan plan;
        if (req.planId() != null) {
            plan = plans.findActiveById(req.planId())
                    .orElseThrow(() -> new BusinessRuleException("Inspection plan not found or not ACTIVE"));
            if (!plan.appliesTo().equals(type)) {
                throw new BusinessRuleException("Plan " + plan.code() + " applies to " + plan.appliesTo() + ", not " + type);
            }
            if (plan.itemId() != null && !plan.itemId().equals(item.id())) {
                throw new BusinessRuleException("Plan " + plan.code() + " is scoped to a different item");
            }
        } else {
            plan = plans.resolveActivePlan(type, item.id(), item.categoryId())
                    .orElseThrow(() -> new BusinessRuleException("No active " + type + " inspection plan found for " + item.code()));
        }

        FactoryRef factory = factories.find(req.factoryId()).orElseThrow(() -> new NotFoundException("Factory not found"));
        String no = numbering.next(factory.id(), factory.code(), "QC", ZoneId.of(factory.timezone()));
        UUID id = UUID.randomUUID();
        UUID me = currentStaff();
        Instant now = clock.instant();
        String uom = req.uom() == null || req.uom().isBlank() ? item.baseUom() : req.uom().trim().toUpperCase(Locale.ROOT);
        jdbc.update("""
                insert into qc.inspection(id, created_by, updated_by, no, plan_id, plan_code, plan_version,
                    inspection_type, factory_id, subject_type, subject_id, item_id, lot_id, lot_no,
                    sample_qty, uom, status, started_at, command_id)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'OPEN', ?, ?)""",
                id, me, me, no, plan.id(), plan.code(), plan.planVersion(), type, req.factoryId(),
                subjectType, req.subjectId(), item.id(), req.lotId(), lotNo,
                req.sampleQty(), uom, Timestamp.from(now), commandId);

        InspectionDetail detail = loadDetail(loadHeader(id));
        audit.record("QC_INSPECTION_OPENED", "qc_inspection", id, req.factoryId(), null, detail);
        return detail;
    }

    InspectionDetail upsertResults(UUID id, InspectionResultsUpsertRequest req) {
        InspectionHeader h = lockHeader(id);
        requireFactoryInspect(h.factoryId());
        requireOpen(h);

        Map<UUID, ChecklistMeta> checklist = loadChecklistMeta(h.planId());
        UUID me = currentStaff();
        Instant now = clock.instant();
        for (InspectionResultUpsertItem r : req.results()) {
            ChecklistMeta meta = checklist.get(r.checklistItemId());
            if (meta == null) {
                throw new BusinessRuleException("Checklist item " + r.checklistItemId() + " does not belong to plan " + h.planCode());
            }
            String resolved = QcValidation.resolveChecklistResult(
                    meta.checkType(), meta.specMin(), meta.specMax(),
                    r.valueNumeric(), r.valueText(), r.result());
            jdbc.update("""
                    insert into qc.inspection_result(id, inspection_id, checklist_item_id, value_text, value_numeric, result, note, recorded_by, recorded_at)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    on conflict (inspection_id, checklist_item_id) do update
                       set value_text = excluded.value_text,
                           value_numeric = excluded.value_numeric,
                           result = excluded.result,
                           note = excluded.note,
                           recorded_by = excluded.recorded_by,
                           recorded_at = excluded.recorded_at""",
                    UUID.randomUUID(), id, r.checklistItemId(), blankToNull(r.valueText()),
                    r.valueNumeric(), resolved, blankToNull(r.note()), me, Timestamp.from(now));
        }
        InspectionDetail detail = loadDetail(loadHeader(id));
        audit.record("QC_RESULTS_RECORDED", "qc_inspection", id, h.factoryId(), null, Map.of("count", req.results().size()));
        return detail;
    }

    InspectionDetail addDefect(UUID id, DefectCreateRequest req, UUID commandId) {
        if (commandId != null) {
            Idempotency.lock(jdbc, "qc-defect", commandId);
            List<Map<String, Object>> existing = jdbc.queryForList(
                    "select inspection_id, defect_code_id, qty, recorded_by from qc.defect where command_id = ?", commandId);
            if (!existing.isEmpty()) {
                Map<String, Object> row = existing.get(0);
                if (!id.equals(row.get("inspection_id"))
                        || !req.defectCodeId().equals(row.get("defect_code_id"))
                        || req.qty().compareTo((BigDecimal) row.get("qty")) != 0
                        || !Objects.equals(currentStaff(), row.get("recorded_by"))) {
                    throw new ConflictException("This Idempotency-Key was already used for a different defect");
                }
                InspectionHeader h = loadHeader(id);
                requireVisible(h.factoryId());
                return loadDetail(h).asDuplicate();
            }
        }
        InspectionHeader h = lockHeader(id);
        requireFactoryInspect(h.factoryId());
        requireOpen(h);

        List<Map<String, Object>> codeRows = jdbc.queryForList(
                "select id, code, default_severity, active from qc.defect_code where id = ?", req.defectCodeId());
        if (codeRows.isEmpty()) {
            throw new BusinessRuleException("Defect code not found");
        }
        Map<String, Object> codeRow = codeRows.get(0);
        if (!Boolean.TRUE.equals(codeRow.get("active"))) {
            throw new BusinessRuleException("Defect code " + codeRow.get("code") + " is inactive");
        }
        String severity = req.severity() == null || req.severity().isBlank()
                ? (String) codeRow.get("default_severity")
                : req.severity().trim().toUpperCase(Locale.ROOT);
        if (!QcValidation.SEVERITIES.contains(severity)) {
            throw new BusinessRuleException("Severity must be MINOR, MAJOR, or CRITICAL");
        }

        UUID defectId = UUID.randomUUID();
        UUID me = currentStaff();
        jdbc.update("""
                insert into qc.defect(id, inspection_id, defect_code_id, qty, severity, note, recorded_by, recorded_at, command_id)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                defectId, id, req.defectCodeId(), req.qty(), severity, blankToNull(req.note()), me,
                Timestamp.from(clock.instant()), commandId);

        InspectionDetail detail = loadDetail(loadHeader(id));
        audit.record("QC_DEFECT_RECORDED", "qc_inspection", id, h.factoryId(), null,
                Map.of("defectId", defectId, "defectCode", codeRow.get("code"), "qty", req.qty(), "severity", severity));
        return detail;
    }

    InspectionDetail complete(UUID id, InspectionCompleteRequest req, UUID commandId) {
        Idempotency.lock(jdbc, "qc-complete", commandId);
        List<InspectionHeader> already = jdbc.query(
                "select id, no, plan_id, plan_code, plan_version, inspection_type, factory_id, subject_type, subject_id, "
                        + "item_id, lot_id, lot_no, sample_qty, uom, status, inspector_id, started_at, completed_at, decision_note, "
                        + "created_by, complete_command_id from qc.inspection where complete_command_id = ?",
                (rs, n) -> mapHeader(rs), commandId);
        if (!already.isEmpty()) {
            InspectionHeader prev = already.get(0);
            String requestedOutcome = req.outcome() == null ? "" : req.outcome().trim().toUpperCase(Locale.ROOT);
            if (!prev.id().equals(id)
                    || !Objects.equals(currentStaff(), prev.inspectorId())
                    || !prev.status().equals(requestedOutcome)) {
                throw new ConflictException("IDEMPOTENCY_KEY_REUSED",
                        "This Idempotency-Key was already used for a different inspection completion");
            }
            requireVisible(prev.factoryId());
            return loadDetail(prev).asDuplicate();
        }

        InspectionHeader h = lockHeader(id);
        requireFactoryInspect(h.factoryId());
        requireOpen(h);

        List<InspectionChecklistEntry> entries = loadChecklistWithResults(id, h.planId());
        List<Integer> missingRequired = entries.stream()
                .filter(e -> e.required() && e.result() == null)
                .map(InspectionChecklistEntry::seq)
                .toList();
        if (!missingRequired.isEmpty()) {
            throw new BusinessRuleException("REQUIRED_CHECKLIST_INCOMPLETE",
                    "Required checklist item(s) missing results: seq " + missingRequired);
        }

        boolean criticalItemFailed = entries.stream()
                .anyMatch(e -> e.critical() && "FAIL".equals(e.result()));
        Integer criticalDefects = jdbc.queryForObject(
                "select count(*) from qc.defect where inspection_id = ? and severity = 'CRITICAL'",
                Integer.class, id);
        boolean hasCriticalFailure = criticalItemFailed || (criticalDefects != null && criticalDefects > 0);
        String outcome = QcValidation.validateOutcome(req.outcome(), hasCriticalFailure);

        String note = blankToNull(req.decisionNote());
        if ("CONDITIONAL".equals(outcome)) {
            if (!scope.current().can(OVERRIDE, h.factoryId())) {
                throw new AccessDeniedException("Missing " + OVERRIDE + " for conditional QC release");
            }
            if (note == null) {
                throw new BusinessRuleException("A decisionNote is required for CONDITIONAL QC release");
            }
        }
        if (req.extendExpiresAt() != null) {
            if (h.lotId() == null) {
                throw new BusinessRuleException("Cannot extend expiry without an associated lot");
            }
            if ("FAILED".equals(outcome)) {
                throw new BusinessRuleException("Cannot extend lot expiry when inspection outcome is FAILED");
            }
            if (!scope.current().can(OVERRIDE, h.factoryId())) {
                throw new AccessDeniedException("Missing " + OVERRIDE + " to extend lot expiry");
            }
            if (note == null) {
                throw new BusinessRuleException("A decisionNote is required when extending lot expiry");
            }
        }

        if (h.lotId() != null) {
            if ("PASSED".equals(outcome) || "CONDITIONAL".equals(outcome)) {
                if (req.extendExpiresAt() != null) {
                    lotStatuses.extendExpiry(h.lotId(), h.factoryId(), req.extendExpiresAt(), "QC_INSPECTION", id, note);
                } else {
                    lotStatuses.transitionStatus(h.lotId(), h.factoryId(), "AVAILABLE", "QC_INSPECTION", id, note);
                }
            } else {
                String target = Boolean.TRUE.equals(req.keepQuarantined()) ? "QUARANTINE" : "REJECTED";
                lotStatuses.transitionStatus(h.lotId(), h.factoryId(), target, "QC_INSPECTION", id, note);
            }
        }

        UUID me = currentStaff();
        Instant now = clock.instant();
        jdbc.update("""
                update qc.inspection
                   set status = ?, inspector_id = ?, completed_at = ?, decision_note = ?, complete_command_id = ?,
                       updated_by = ?, updated_at = now(), version = version + 1
                 where id = ?""",
                outcome, me, Timestamp.from(now), note, commandId, me, id);

        ItemInfo item = items.find(h.itemId()).orElse(null);
        events.publishEvent(new QcInspectionCompletedEvent(
                id, h.no(), h.factoryId(), h.inspectionType(), h.subjectType(), h.subjectId(),
                h.itemId(), item == null ? "?" : item.code(), h.lotId(), h.lotNo(), outcome, note, me));

        InspectionDetail detail = loadDetail(loadHeader(id));
        audit.record("QC_INSPECTION_COMPLETED", "qc_inspection", id, h.factoryId(),
                Map.of("status", h.status()),
                Map.of("status", outcome, "lotId", h.lotId() == null ? "" : h.lotId().toString(), "decisionNote", note == null ? "" : note));
        return detail;
    }

    // ------------------------------------------------------------ internal helpers
    @Transactional(readOnly = true)
    InspectionHeader loadHeader(UUID id) {
        List<InspectionHeader> rows = jdbc.query(
                "select id, no, plan_id, plan_code, plan_version, inspection_type, factory_id, subject_type, subject_id, "
                        + "item_id, lot_id, lot_no, sample_qty, uom, status, inspector_id, started_at, completed_at, decision_note, "
                        + "created_by, complete_command_id from qc.inspection where id = ?",
                (rs, n) -> mapHeader(rs), id);
        if (rows.isEmpty()) {
            throw new NotFoundException("Inspection not found");
        }
        return rows.get(0);
    }

    InspectionHeader lockHeader(UUID id) {
        List<InspectionHeader> rows = jdbc.query(
                "select id, no, plan_id, plan_code, plan_version, inspection_type, factory_id, subject_type, subject_id, "
                        + "item_id, lot_id, lot_no, sample_qty, uom, status, inspector_id, started_at, completed_at, decision_note, "
                        + "created_by, complete_command_id from qc.inspection where id = ? for update",
                (rs, n) -> mapHeader(rs), id);
        if (rows.isEmpty()) {
            throw new NotFoundException("Inspection not found");
        }
        return rows.get(0);
    }

    private InspectionDetail loadDetail(InspectionHeader h) {
        ItemInfo item = items.find(h.itemId()).orElse(null);
        LotInfo lot = h.lotId() == null ? null : lots.find(h.lotId()).orElse(null);
        List<InspectionChecklistEntry> checklist = loadChecklistWithResults(h.id(), h.planId());
        List<DefectResponse> defects = jdbc.query("""
                select d.id, d.defect_code_id, c.code, c.name, d.qty, d.severity, d.note, d.recorded_by, d.recorded_at
                  from qc.defect d
                  join qc.defect_code c on c.id = d.defect_code_id
                 where d.inspection_id = ?
                 order by d.recorded_at asc""",
                (rs, n) -> new DefectResponse(
                        rs.getObject("id", UUID.class),
                        rs.getObject("defect_code_id", UUID.class),
                        rs.getString("code"),
                        rs.getString("name"),
                        rs.getBigDecimal("qty"),
                        rs.getString("severity"),
                        rs.getString("note"),
                        rs.getObject("recorded_by", UUID.class),
                        rs.getTimestamp("recorded_at").toInstant()),
                h.id());
        List<AttachmentResponse> attachments = loadAttachments(h.id(), checklist, defects);
        return new InspectionDetail(
                h.id(), h.no(), h.factoryId(), h.planId(), h.planCode(), h.planVersion(),
                h.inspectionType(), h.subjectType(), h.subjectId(),
                h.itemId(), item == null ? "?" : item.code(), item == null ? "?" : item.name(),
                h.lotId(), h.lotNo(), lot == null ? null : lot.status(), lot == null ? null : lot.expiresAt(),
                h.sampleQty(), h.uom(), h.status(), h.inspectorId(), h.startedAt(), h.completedAt(),
                h.decisionNote(), false, checklist, defects, attachments);
    }

    private List<InspectionChecklistEntry> loadChecklistWithResults(UUID inspectionId, UUID planId) {
        return jdbc.query("""
                select c.id as checklist_item_id, c.seq, c.description, c.check_type, c.spec_min, c.spec_max,
                       c.uom, c.critical, c.required,
                       r.id as result_id, r.value_text, r.value_numeric, r.result, r.note, r.recorded_by, r.recorded_at
                  from qc.checklist_item c
                  left join qc.inspection_result r
                    on r.checklist_item_id = c.id and r.inspection_id = ?
                 where c.plan_id = ?
                 order by c.seq""",
                (rs, n) -> {
                    Timestamp recAt = rs.getTimestamp("recorded_at");
                    return new InspectionChecklistEntry(
                            rs.getObject("checklist_item_id", UUID.class),
                            rs.getInt("seq"),
                            rs.getString("description"),
                            rs.getString("check_type"),
                            rs.getBigDecimal("spec_min"),
                            rs.getBigDecimal("spec_max"),
                            rs.getString("uom"),
                            rs.getBoolean("critical"),
                            rs.getBoolean("required"),
                            rs.getObject("result_id", UUID.class),
                            rs.getString("value_text"),
                            rs.getBigDecimal("value_numeric"),
                            rs.getString("result"),
                            rs.getString("note"),
                            rs.getObject("recorded_by", UUID.class),
                            recAt == null ? null : recAt.toInstant());
                }, inspectionId, planId);
    }

    private List<AttachmentResponse> loadAttachments(UUID inspectionId, List<InspectionChecklistEntry> checklist,
                                                     List<DefectResponse> defects) {
        List<UUID> ownerIds = new ArrayList<>();
        ownerIds.add(inspectionId);
        checklist.stream().map(InspectionChecklistEntry::resultId).filter(Objects::nonNull).forEach(ownerIds::add);
        defects.stream().map(DefectResponse::id).forEach(ownerIds::add);
        return named.query("""
                select id, owner_type, owner_id, file_name, content_type, size_bytes, sha256, captured_at, captured_by
                  from qc.attachment
                 where owner_id in (:ownerIds)
                 order by captured_at asc""",
                new MapSqlParameterSource("ownerIds", ownerIds),
                (rs, n) -> new AttachmentResponse(
                        rs.getObject("id", UUID.class),
                        rs.getString("owner_type"),
                        rs.getObject("owner_id", UUID.class),
                        rs.getString("file_name"),
                        rs.getString("content_type"),
                        rs.getLong("size_bytes"),
                        rs.getString("sha256"),
                        rs.getTimestamp("captured_at").toInstant(),
                        rs.getObject("captured_by", UUID.class)));
    }

    private Map<UUID, ChecklistMeta> loadChecklistMeta(UUID planId) {
        Map<UUID, ChecklistMeta> map = new HashMap<>();
        jdbc.query("select id, check_type, spec_min, spec_max from qc.checklist_item where plan_id = ?",
                rs -> {
                    map.put(rs.getObject("id", UUID.class), new ChecklistMeta(
                            rs.getString("check_type"),
                            rs.getBigDecimal("spec_min"),
                            rs.getBigDecimal("spec_max")));
                }, planId);
        return map;
    }

    void requireVisible(UUID factoryId) {
        if (!scope.current().can(VIEW, factoryId)) {
            throw new NotFoundException("Inspection not found");
        }
    }

    void requireFactoryInspect(UUID factoryId) {
        ScopeContext ctx = scope.current();
        if (!ctx.can(VIEW, factoryId)) {
            throw new NotFoundException("Factory not found");
        }
        if (!ctx.can(INSPECT, factoryId)) {
            throw new AccessDeniedException("Missing " + INSPECT + " for this factory");
        }
    }

    private static void requireOpen(InspectionHeader h) {
        if (!"OPEN".equals(h.status())) {
            throw new ConflictException("Inspection " + h.no() + " is already " + h.status());
        }
    }

    private static String normalizeType(String raw) {
        String s = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
        if (!QcValidation.PLAN_TYPES.contains(s)) {
            throw new BusinessRuleException("inspectionType must be INCOMING, IN_PROCESS, or FINAL");
        }
        return s;
    }

    private static String normalizeSubjectType(String raw) {
        String s = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
        if (!SUBJECT_TYPES.contains(s)) {
            throw new BusinessRuleException("Unsupported subjectType: " + raw);
        }
        return s;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static InspectionHeader mapHeader(java.sql.ResultSet rs) throws java.sql.SQLException {
        Timestamp comp = rs.getTimestamp("completed_at");
        return new InspectionHeader(
                rs.getObject("id", UUID.class),
                rs.getString("no"),
                rs.getObject("plan_id", UUID.class),
                rs.getString("plan_code"),
                rs.getInt("plan_version"),
                rs.getString("inspection_type"),
                rs.getObject("factory_id", UUID.class),
                rs.getString("subject_type"),
                rs.getObject("subject_id", UUID.class),
                rs.getObject("item_id", UUID.class),
                rs.getObject("lot_id", UUID.class),
                rs.getString("lot_no"),
                rs.getBigDecimal("sample_qty"),
                rs.getString("uom"),
                rs.getString("status"),
                rs.getObject("inspector_id", UUID.class),
                rs.getTimestamp("started_at").toInstant(),
                comp == null ? null : comp.toInstant(),
                rs.getString("decision_note"),
                rs.getObject("created_by", UUID.class));
    }

    private static UUID currentStaff() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof AuditablePrincipal p) {
            return p.auditId();
        }
        throw new AccessDeniedException("Not authenticated");
    }

    private static UUID currentStaffOrNull() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getPrincipal() instanceof AuditablePrincipal p ? p.auditId() : null;
    }

    record InspectionHeader(UUID id, String no, UUID planId, String planCode, int planVersion,
                            String inspectionType, UUID factoryId, String subjectType, UUID subjectId,
                            UUID itemId, UUID lotId, String lotNo, BigDecimal sampleQty, String uom,
                            String status, UUID inspectorId, Instant startedAt, Instant completedAt,
                            String decisionNote, UUID createdBy) { }

    private record InspectionRow(UUID id, String no, UUID factoryId, String inspectionType, String subjectType,
                                 UUID subjectId, UUID itemId, UUID lotId, String lotNo, String status,
                                 String planCode, int planVersion, Instant startedAt, Instant completedAt) { }

    private record ChecklistMeta(String checkType, BigDecimal specMin, BigDecimal specMax) { }
}
