package com.pms.wo;

import com.pms.platform.audit.AuditService;
import com.pms.platform.idempotency.Idempotency;
import com.pms.platform.audit.AuditablePrincipal;
import com.pms.platform.audit.AuditService;
import com.pms.platform.idempotency.Idempotency;
import com.pms.platform.scope.ScopeContext;
import com.pms.platform.scope.ScopeGuard;
import com.pms.platform.scope.ShiftDirectory;
import com.pms.platform.scope.WorkstationDirectory;
import com.pms.platform.scope.WorkstationDirectory.WorkstationRef;
import com.pms.platform.web.BusinessRuleException;
import com.pms.platform.web.ConflictException;
import com.pms.platform.web.NotFoundException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Managed downtime reason categories and workstation downtime recording.
 * Preserves {@link Idempotency#lock} guarantees on start/stop writes and strictly avoids importing {@code com.pms.org}.
 */
@Service
@Transactional
class DowntimeService {

    private static final String VIEW = "DOWNTIME_VIEW", RECORD = "DOWNTIME_RECORD";

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;
    private final WorkstationDirectory workstations;
    private final ShiftDirectory shifts;
    private final ScopeGuard scope;
    private final AuditService audit;
    private final Clock clock;

    DowntimeService(JdbcTemplate jdbc, WorkstationDirectory workstations, ShiftDirectory shifts,
                    ScopeGuard scope, AuditService audit, Clock clock) {
        this.jdbc = jdbc;
        this.named = new NamedParameterJdbcTemplate(jdbc);
        this.workstations = workstations;
        this.shifts = shifts;
        this.scope = scope;
        this.audit = audit;
        this.clock = clock;
    }

    // ------------------------------------------------------------ Categories
    @Transactional(readOnly = true)
    List<DowntimeCategoryResponse> listCategories(Boolean active) {
        StringBuilder sql = new StringBuilder("select id, code, name, planned, active from wo.downtime_category where 1 = 1");
        if (active != null) {
            return jdbc.query(sql.append(" and active = ? order by code").toString(),
                    (rs, n) -> mapCategory(rs), active);
        }
        return jdbc.query(sql.append(" order by code").toString(), (rs, n) -> mapCategory(rs));
    }

    DowntimeCategoryResponse createCategory(DowntimeCategoryCreateRequest req) {
        String code = req.code().trim().toUpperCase();
        UUID id = UUID.randomUUID(), me = currentStaff();
        boolean planned = Boolean.TRUE.equals(req.planned());
        try {
            jdbc.update("""
                    insert into wo.downtime_category(id, code, name, planned, created_by, updated_by)
                    values (?, ?, ?, ?, ?, ?)""", id, code, req.name().trim(), planned, me, me);
        } catch (DuplicateKeyException e) {
            throw new ConflictException("DOWNTIME_CATEGORY_DUPLICATE", "Downtime category " + code + " already exists");
        }
        DowntimeCategoryResponse res = loadCategory(id);
        audit.record("DOWNTIME_CATEGORY_CREATED", "downtime_category", id, null, null, res);
        return res;
    }

    DowntimeCategoryResponse updateCategory(UUID id, DowntimeCategoryUpdateRequest req) {
        DowntimeCategoryResponse before = loadCategory(id);
        boolean planned = req.planned() == null ? before.planned() : req.planned();
        boolean active = req.active() == null ? before.active() : req.active();
        jdbc.update("""
                update wo.downtime_category
                   set name = ?, planned = ?, active = ?, updated_by = ?, updated_at = now()
                 where id = ?""", req.name().trim(), planned, active, currentStaff(), id);
        DowntimeCategoryResponse after = loadCategory(id);
        audit.record("DOWNTIME_CATEGORY_UPDATED", "downtime_category", id, null, before, after);
        return after;
    }

    // ------------------------------------------------------------ Events
    @Transactional(readOnly = true)
    DowntimePage listEvents(UUID factoryId, UUID workstationId, UUID woId, Boolean openOnly, int page, int size) {
        Set<UUID> visible = scope.current().factoryIds(VIEW);
        if (visible.isEmpty()) return new DowntimePage(List.of(), 0);
        if (factoryId != null && !visible.contains(factoryId)) {
            throw new NotFoundException("Factory not found");
        }
        StringBuilder where = new StringBuilder(" where factory_id in (:factoryIds)");
        MapSqlParameterSource params = new MapSqlParameterSource("factoryIds", visible);
        if (factoryId != null) {
            where.append(" and factory_id = :factoryId");
            params.addValue("factoryId", factoryId);
        }
        if (workstationId != null) {
            where.append(" and workstation_id = :workstationId");
            params.addValue("workstationId", workstationId);
        }
        if (woId != null) {
            where.append(" and wo_id = :woId");
            params.addValue("woId", woId);
        }
        if (Boolean.TRUE.equals(openOnly)) {
            where.append(" and ended_at is null");
        } else if (Boolean.FALSE.equals(openOnly)) {
            where.append(" and ended_at is not null");
        }
        Long total = named.queryForObject("select count(*) from wo.downtime_event" + where, params, Long.class);
        int safePage = Math.max(page, 0), safeSize = Math.min(Math.max(size, 1), 200);
        params.addValue("limit", safeSize).addValue("offset", (long) safePage * safeSize);
        List<DowntimeEventResponse> items = named.query("""
                select id, factory_id, workstation_id, workstation_code, wo_id, wo_no, shift_id,
                       category_id, category_code, planned, reason, started_at, ended_at, duration_seconds,
                       recorded_by, stopped_by
                  from wo.downtime_event""" + where + " order by started_at desc limit :limit offset :offset",
                params, (rs, n) -> mapEvent(rs, false));
        return new DowntimePage(items, total == null ? 0L : total);
    }

    DowntimeEventResponse start(UUID commandId, StartDowntimeRequest req) {
        Idempotency.lock(jdbc, "downtime-start", commandId);
        Optional<DowntimeEventResponse> existing = findByStartCommand(commandId);
        if (existing.isPresent()) {
            DowntimeEventResponse row = existing.get();
            requireRecordScope(row.factoryId());
            return withDuplicate(row, true);
        }

        WorkstationRef ws = workstations.findWorkstation(req.workstationId())
                .orElseThrow(() -> new NotFoundException("Workstation not found"));
        requireRecordScope(ws.factoryId());
        if (!ws.active()) {
            throw new BusinessRuleException("WORKSTATION_INACTIVE", "Workstation " + ws.code() + " is inactive");
        }

        DowntimeCategoryResponse category = findActiveCategoryByCode(req.categoryCode());
        String woNo = null;
        if (req.woId() != null) {
            woNo = validateWorkOrderInFactory(req.woId(), ws.factoryId());
        }
        Instant startedAt = req.startedAt() == null ? clock.instant() : req.startedAt();
        UUID resolvedShiftId = resolveShiftId(ws, req.shiftId(), startedAt);

        Integer openCount = jdbc.queryForObject(
                "select count(*) from wo.downtime_event where workstation_id = ? and ended_at is null",
                Integer.class, ws.id());
        if (openCount != null && openCount > 0) {
            throw new ConflictException("WORKSTATION_ALREADY_DOWN", "Workstation " + ws.code() + " already has an open downtime event");
        }

        UUID id = UUID.randomUUID(), me = currentStaff();
        try {
            jdbc.update("""
                    insert into wo.downtime_event(id, factory_id, workstation_id, workstation_code, wo_id, wo_no, shift_id,
                                                  category_id, category_code, planned, reason, started_at, recorded_by, start_command_id)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                    id, ws.factoryId(), ws.id(), ws.code(), req.woId(), woNo, resolvedShiftId,
                    category.id(), category.code(), category.planned(), blankToNull(req.reason()),
                    Timestamp.from(startedAt), me, commandId);
        } catch (DuplicateKeyException e) {
            throw new ConflictException("WORKSTATION_ALREADY_DOWN", "Workstation " + ws.code() + " already has an open downtime event");
        }

        DowntimeEventResponse created = loadEvent(id, false);
        audit.record("DOWNTIME_STARTED", "downtime_event", id, ws.factoryId(), null, created);
        return created;
    }

    DowntimeEventResponse stop(UUID eventId, UUID commandId, StopDowntimeRequest req) {
        Idempotency.lock(jdbc, "downtime-stop", commandId);
        Optional<DowntimeEventResponse> replayed = findByStopCommand(commandId);
        if (replayed.isPresent()) {
            DowntimeEventResponse row = replayed.get();
            requireRecordScope(row.factoryId());
            return withDuplicate(row, true);
        }

        DowntimeEventResponse current = loadEventForUpdate(eventId);
        requireRecordScope(current.factoryId());
        if (current.endedAt() != null) {
            throw new ConflictException("DOWNTIME_ALREADY_STOPPED", "Downtime event is already stopped");
        }

        Instant endedAt = req != null && req.endedAt() != null ? req.endedAt() : clock.instant();
        long durationSeconds = computeDurationSeconds(current.startedAt(), endedAt);
        String nextReason = req != null && req.reason() != null && !req.reason().isBlank()
                ? req.reason().trim() : current.reason();
        UUID me = currentStaff();

        jdbc.update("""
                update wo.downtime_event
                   set ended_at = ?, duration_seconds = ?, reason = ?, stopped_by = ?, stop_command_id = ?, updated_at = now()
                 where id = ?""",
                Timestamp.from(endedAt), durationSeconds, nextReason, me, commandId, eventId);

        DowntimeEventResponse stopped = loadEvent(eventId, false);
        audit.record("DOWNTIME_STOPPED", "downtime_event", eventId, current.factoryId(), current, stopped);
        return stopped;
    }

    // ------------------------------------------------------------ Pure helper / validation logic (unit-testable)
    static long computeDurationSeconds(Instant startedAt, Instant endedAt) {
        if (endedAt.isBefore(startedAt)) {
            throw new BusinessRuleException("INVALID_DOWNTIME_END", "endedAt cannot be before startedAt");
        }
        return Duration.between(startedAt, endedAt).getSeconds();
    }

    // ------------------------------------------------------------ Persistence & scope helpers
    private void requireRecordScope(UUID factoryId) {
        ScopeContext ctx = scope.current();
        if (!ctx.can(VIEW, factoryId)) throw new NotFoundException("Workstation not found");
        if (!ctx.can(RECORD, factoryId)) throw new AccessDeniedException("Missing DOWNTIME_RECORD for this factory");
    }

    private DowntimeCategoryResponse findActiveCategoryByCode(String code) {
        try {
            DowntimeCategoryResponse cat = jdbc.queryForObject(
                    "select id, code, name, planned, active from wo.downtime_category where code = ?",
                    (rs, n) -> mapCategory(rs), code.trim().toUpperCase());
            if (!cat.active()) {
                throw new BusinessRuleException("DOWNTIME_CATEGORY_INVALID", "Downtime category " + cat.code() + " is inactive");
            }
            return cat;
        } catch (EmptyResultDataAccessException e) {
            throw new BusinessRuleException("DOWNTIME_CATEGORY_INVALID", "Unknown downtime category: " + code.trim().toUpperCase());
        }
    }

    private String validateWorkOrderInFactory(UUID woId, UUID factoryId) {
        try {
            var row = jdbc.queryForMap("select no, factory_id from wo.work_order where id = ?", woId);
            UUID woFactory = (UUID) row.get("factory_id");
            if (!factoryId.equals(woFactory)) {
                throw new BusinessRuleException("DOWNTIME_WO_FACTORY_MISMATCH", "Work order does not belong to the workstation's factory");
            }
            return (String) row.get("no");
        } catch (EmptyResultDataAccessException e) {
            throw new NotFoundException("Work order not found");
        }
    }

    private UUID resolveShiftId(WorkstationRef ws, UUID requestedShiftId, Instant startedAt) {
        if (requestedShiftId != null) {
            ShiftDirectory.ShiftRef ref = shifts.findShift(requestedShiftId)
                    .orElseThrow(() -> new BusinessRuleException("DOWNTIME_SHIFT_INVALID", "Shift not found"));
            if (!ws.factoryId().equals(ref.factoryId())) {
                throw new BusinessRuleException("DOWNTIME_SHIFT_FACTORY_MISMATCH", "Shift does not belong to the workstation's factory");
            }
            return ref.id();
        }
        return shifts.currentShiftForWorkstation(ws.id(), startedAt).map(ShiftDirectory.ShiftRef::id).orElse(null);
    }

    private DowntimeCategoryResponse loadCategory(UUID id) {
        try {
            return jdbc.queryForObject("select id, code, name, planned, active from wo.downtime_category where id = ?",
                    (rs, n) -> mapCategory(rs), id);
        } catch (EmptyResultDataAccessException e) {
            throw new NotFoundException("Downtime category not found");
        }
    }

    private Optional<DowntimeEventResponse> findByStartCommand(UUID commandId) {
        return jdbc.query("""
                select id, factory_id, workstation_id, workstation_code, wo_id, wo_no, shift_id,
                       category_id, category_code, planned, reason, started_at, ended_at, duration_seconds,
                       recorded_by, stopped_by
                  from wo.downtime_event where start_command_id = ?""",
                (rs, n) -> mapEvent(rs, true), commandId).stream().findFirst();
    }

    private Optional<DowntimeEventResponse> findByStopCommand(UUID commandId) {
        return jdbc.query("""
                select id, factory_id, workstation_id, workstation_code, wo_id, wo_no, shift_id,
                       category_id, category_code, planned, reason, started_at, ended_at, duration_seconds,
                       recorded_by, stopped_by
                  from wo.downtime_event where stop_command_id = ?""",
                (rs, n) -> mapEvent(rs, true), commandId).stream().findFirst();
    }

    private DowntimeEventResponse loadEvent(UUID id, boolean duplicate) {
        try {
            return jdbc.queryForObject("""
                    select id, factory_id, workstation_id, workstation_code, wo_id, wo_no, shift_id,
                           category_id, category_code, planned, reason, started_at, ended_at, duration_seconds,
                           recorded_by, stopped_by
                      from wo.downtime_event where id = ?""",
                    (rs, n) -> mapEvent(rs, duplicate), id);
        } catch (EmptyResultDataAccessException e) {
            throw new NotFoundException("Downtime event not found");
        }
    }

    private DowntimeEventResponse loadEventForUpdate(UUID id) {
        try {
            return jdbc.queryForObject("""
                    select id, factory_id, workstation_id, workstation_code, wo_id, wo_no, shift_id,
                           category_id, category_code, planned, reason, started_at, ended_at, duration_seconds,
                           recorded_by, stopped_by
                      from wo.downtime_event where id = ? for update""",
                    (rs, n) -> mapEvent(rs, false), id);
        } catch (EmptyResultDataAccessException e) {
            throw new NotFoundException("Downtime event not found");
        }
    }

    private static DowntimeCategoryResponse mapCategory(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new DowntimeCategoryResponse(rs.getObject("id", UUID.class), rs.getString("code"),
                rs.getString("name"), rs.getBoolean("planned"), rs.getBoolean("active"));
    }

    private static DowntimeEventResponse mapEvent(java.sql.ResultSet rs, boolean duplicate) throws java.sql.SQLException {
        Timestamp ended = rs.getTimestamp("ended_at");
        Long dur = rs.getObject("duration_seconds") == null ? null : rs.getLong("duration_seconds");
        return new DowntimeEventResponse(
                rs.getObject("id", UUID.class),
                rs.getObject("factory_id", UUID.class),
                rs.getObject("workstation_id", UUID.class),
                rs.getString("workstation_code"),
                rs.getObject("wo_id", UUID.class),
                rs.getString("wo_no"),
                rs.getObject("shift_id", UUID.class),
                rs.getObject("category_id", UUID.class),
                rs.getString("category_code"),
                rs.getBoolean("planned"),
                rs.getString("reason"),
                rs.getTimestamp("started_at").toInstant(),
                ended == null ? null : ended.toInstant(),
                dur,
                rs.getObject("recorded_by", UUID.class),
                rs.getObject("stopped_by", UUID.class),
                duplicate);
    }

    private static DowntimeEventResponse withDuplicate(DowntimeEventResponse e, boolean duplicate) {
        return new DowntimeEventResponse(e.id(), e.factoryId(), e.workstationId(), e.workstationCode(),
                e.woId(), e.woNo(), e.shiftId(), e.categoryId(), e.categoryCode(), e.planned(),
                e.reason(), e.startedAt(), e.endedAt(), e.durationSeconds(), e.recordedBy(), e.stoppedBy(), duplicate);
    }

    private static UUID currentStaff() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof AuditablePrincipal p) return p.auditId();
        throw new AccessDeniedException("Not authenticated");
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
