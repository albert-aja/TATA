package com.pms.org;

import com.pms.platform.audit.AuditService;
import com.pms.platform.audit.AuditablePrincipal;
import com.pms.platform.scope.ScopeContext;
import com.pms.platform.scope.ScopeGuard;
import com.pms.platform.scope.ShiftDirectory;
import com.pms.platform.web.BusinessRuleException;
import com.pms.platform.web.ConflictException;
import com.pms.platform.web.NotFoundException;
import java.sql.Date;
import java.sql.Time;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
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
 * Per-factory shift definitions, shift calendars, and workstation-shift assignments.
 * Uses {@link JdbcTemplate} directly so {@code OrgService} remains the sole user of org Spring Data repositories.
 */
@Service
@Transactional
class ShiftService implements ShiftDirectory {

    private static final String VIEW = "SHIFT_VIEW", MANAGE = "SHIFT_MANAGE";

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;
    private final ScopeGuard scope;
    private final AuditService audit;

    ShiftService(JdbcTemplate jdbc, ScopeGuard scope, AuditService audit) {
        this.jdbc = jdbc;
        this.named = new NamedParameterJdbcTemplate(jdbc);
        this.scope = scope;
        this.audit = audit;
    }

    // ------------------------------------------------------------ ShiftDirectory public API
    @Override
    @Transactional(readOnly = true)
    public Optional<ShiftRef> findShift(UUID shiftId) {
        return jdbc.query("""
                select id, factory_id, code, name, start_time, end_time, break_minutes, crosses_midnight, active
                  from org.shift where id = ?""",
                (rs, n) -> new ShiftRef(rs.getObject("id", UUID.class), rs.getObject("factory_id", UUID.class),
                        rs.getString("code"), rs.getString("name"),
                        rs.getTime("start_time").toLocalTime(), rs.getTime("end_time").toLocalTime(),
                        rs.getInt("break_minutes"), rs.getBoolean("crosses_midnight"), rs.getBoolean("active")),
                shiftId).stream().findFirst();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<ShiftRef> currentShiftForWorkstation(UUID workstationId, Instant at) {
        List<Map<String, Object>> wsRows = jdbc.queryForList("""
                select w.factory_id, f.timezone
                  from org.workstation w
                  join org.factory f on f.id = w.factory_id
                 where w.id = ?""", workstationId);
        if (wsRows.isEmpty()) return Optional.empty();
        UUID factoryId = (UUID) wsRows.get(0).get("factory_id");
        ZoneId zone = parseZone((String) wsRows.get(0).get("timezone"));
        ZonedDateTime zdt = at.atZone(zone);
        LocalDate today = zdt.toLocalDate();
        LocalDate yesterday = today.minusDays(1);
        LocalTime nowTime = zdt.toLocalTime();

        record Candidate(ShiftRef shift, LocalDate effectiveFrom, LocalDate effectiveTo) { }
        List<Candidate> assigned = jdbc.query("""
                select s.id, s.factory_id, s.code, s.name, s.start_time, s.end_time, s.break_minutes, s.crosses_midnight, s.active,
                       ws.effective_from, ws.effective_to
                  from org.workstation_shift ws
                  join org.shift s on s.id = ws.shift_id
                 where ws.workstation_id = ? and ws.active = true and s.active = true
                 order by s.start_time, s.code""",
                (rs, n) -> new Candidate(
                        new ShiftRef(rs.getObject("id", UUID.class), rs.getObject("factory_id", UUID.class),
                                rs.getString("code"), rs.getString("name"),
                                rs.getTime("start_time").toLocalTime(), rs.getTime("end_time").toLocalTime(),
                                rs.getInt("break_minutes"), rs.getBoolean("crosses_midnight"), rs.getBoolean("active")),
                        rs.getDate("effective_from").toLocalDate(),
                        rs.getDate("effective_to") == null ? null : rs.getDate("effective_to").toLocalDate()),
                workstationId);

        for (Candidate c : assigned) {
            ShiftRef s = c.shift();
            if (isEffectiveOn(yesterday, c.effectiveFrom(), c.effectiveTo())
                    && s.crossesMidnight()
                    && matchesOvernightTail(nowTime, s.endTime())
                    && isCalendarWorking(factoryId, yesterday, s.id())) {
                return Optional.of(s);
            }
            if (isEffectiveOn(today, c.effectiveFrom(), c.effectiveTo())
                    && matchesWindow(nowTime, s.startTime(), s.endTime(), s.crossesMidnight())
                    && isCalendarWorking(factoryId, today, s.id())) {
                return Optional.of(s);
            }
        }
        return Optional.empty();
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, Integer> plannedMinutesByWorkstation(UUID factoryId, LocalDate from, LocalDate to) {
        if (factoryId == null || from == null || to == null || to.isBefore(from)) {
            return Map.of();
        }
        record WsShiftRow(UUID workstationId, UUID shiftId, LocalTime start, LocalTime end,
                          int breakMinutes, boolean crossesMidnight, LocalDate effectiveFrom, LocalDate effectiveTo) { }
        List<WsShiftRow> rows = jdbc.query("""
                select ws.workstation_id, s.id as shift_id, s.start_time, s.end_time,
                       s.break_minutes, s.crosses_midnight, ws.effective_from, ws.effective_to
                  from org.workstation_shift ws
                  join org.workstation w on w.id = ws.workstation_id
                  join org.shift s on s.id = ws.shift_id
                 where w.factory_id = ?
                   and w.active = true
                   and ws.active = true
                   and s.active = true
                   and ws.effective_from <= ?
                   and (ws.effective_to is null or ws.effective_to >= ?)""",
                (rs, n) -> new WsShiftRow(
                        rs.getObject("workstation_id", UUID.class),
                        rs.getObject("shift_id", UUID.class),
                        rs.getTime("start_time").toLocalTime(),
                        rs.getTime("end_time").toLocalTime(),
                        rs.getInt("break_minutes"),
                        rs.getBoolean("crosses_midnight"),
                        rs.getDate("effective_from").toLocalDate(),
                        rs.getDate("effective_to") == null ? null : rs.getDate("effective_to").toLocalDate()),
                factoryId, Date.valueOf(to), Date.valueOf(from));
        if (rows.isEmpty()) {
            return Map.of();
        }
        Map<LocalDate, Map<UUID, Boolean>> calOverrides = new HashMap<>();
        jdbc.query("""
                select shift_date, shift_id, is_working
                  from org.shift_calendar
                 where factory_id = ? and shift_date >= ? and shift_date <= ?""",
                rs -> {
                    LocalDate d = rs.getDate("shift_date").toLocalDate();
                    UUID sid = rs.getObject("shift_id", UUID.class);
                    boolean working = rs.getBoolean("is_working");
                    calOverrides.computeIfAbsent(d, k -> new HashMap<>()).put(sid, working);
                },
                factoryId, Date.valueOf(from), Date.valueOf(to));

        Map<UUID, Integer> minutesByWs = new HashMap<>();
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            Map<UUID, Boolean> dayCal = calOverrides.get(d);
            Set<String> seenShiftPerWs = new HashSet<>();
            for (WsShiftRow r : rows) {
                if (!isEffectiveOn(d, r.effectiveFrom(), r.effectiveTo())) {
                    continue;
                }
                if (dayCal != null && Boolean.FALSE.equals(dayCal.get(r.shiftId()))) {
                    continue;
                }
                String dedup = r.workstationId() + ":" + r.shiftId();
                if (!seenShiftPerWs.add(dedup)) {
                    continue;
                }
                int net = shiftNetMinutes(r.start(), r.end(), r.breakMinutes(), r.crossesMidnight());
                minutesByWs.merge(r.workstationId(), net, Integer::sum);
            }
        }
        return minutesByWs;
    }

    static int shiftNetMinutes(LocalTime start, LocalTime end, int breakMinutes, boolean crossesMidnight) {
        if (start == null || end == null || start.equals(end)) {
            return 0;
        }
        long gross;
        if (!crossesMidnight) {
            gross = Duration.between(start, end).toMinutes();
        } else {
            gross = 1440L - Duration.between(end, start).toMinutes();
        }
        if (gross <= 0) {
            return 0;
        }
        return (int) Math.max(0L, gross - Math.max(0, breakMinutes));
    }

    static boolean matchesWindow(LocalTime t, LocalTime start, LocalTime end, boolean crossesMidnight) {
        if (!crossesMidnight) {
            return !t.isBefore(start) && t.isBefore(end);
        }
        return !t.isBefore(start);
    }

    static boolean matchesOvernightTail(LocalTime t, LocalTime end) {
        return t.isBefore(end);
    }

    private static boolean isEffectiveOn(LocalDate d, LocalDate from, LocalDate to) {
        return !d.isBefore(from) && (to == null || !d.isAfter(to));
    }

    private boolean isCalendarWorking(UUID factoryId, LocalDate shiftDate, UUID shiftId) {
        List<Boolean> flags = jdbc.query(
                "select is_working from org.shift_calendar where factory_id = ? and shift_date = ? and shift_id = ?",
                (rs, n) -> rs.getBoolean("is_working"), factoryId, Date.valueOf(shiftDate), shiftId);
        return flags.isEmpty() || Boolean.TRUE.equals(flags.get(0));
    }

    private static ZoneId parseZone(String tz) {
        if (tz == null || tz.isBlank()) return ZoneOffset.UTC;
        try {
            return ZoneId.of(tz);
        } catch (Exception e) {
            return ZoneOffset.UTC;
        }
    }

    // ------------------------------------------------------------ Workstations query
    @Transactional(readOnly = true)
    List<WorkstationSummary> listWorkstations(UUID factoryId, Boolean active) {
        ScopeContext ctx = scope.current();
        Set<UUID> visible = new LinkedHashSet<>();
        visible.addAll(ctx.factoryIds("ORG_VIEW"));
        visible.addAll(ctx.factoryIds("SHIFT_VIEW"));
        visible.addAll(ctx.factoryIds("DOWNTIME_VIEW"));
        visible.addAll(ctx.factoryIds("WO_VIEW"));
        if (visible.isEmpty()) return List.of();
        if (factoryId != null && !visible.contains(factoryId)) {
            throw new NotFoundException("Factory not found");
        }
        StringBuilder sql = new StringBuilder("""
                select id, factory_id, code, name, type, active
                  from org.workstation
                 where factory_id in (:factoryIds)""");
        MapSqlParameterSource params = new MapSqlParameterSource("factoryIds", visible);
        if (factoryId != null) {
            sql.append(" and factory_id = :factoryId");
            params.addValue("factoryId", factoryId);
        }
        if (active != null) {
            sql.append(" and active = :active");
            params.addValue("active", active);
        }
        sql.append(" order by code");
        return named.query(sql.toString(), params, (rs, n) -> new WorkstationSummary(
                rs.getObject("id", UUID.class), rs.getObject("factory_id", UUID.class),
                rs.getString("code"), rs.getString("name"), rs.getString("type"), rs.getBoolean("active")));
    }

    // ------------------------------------------------------------ Shifts CRUD
    @Transactional(readOnly = true)
    PagedItems<ShiftResponse> listShifts(UUID factoryId, Boolean active, int page, int size) {
        Set<UUID> visible = scope.current().factoryIds(VIEW);
        if (visible.isEmpty()) return new PagedItems<>(List.of(), 0);
        if (factoryId != null && !visible.contains(factoryId)) {
            throw new NotFoundException("Factory not found");
        }
        StringBuilder where = new StringBuilder(" where factory_id in (:factoryIds)");
        MapSqlParameterSource params = new MapSqlParameterSource("factoryIds", visible);
        if (factoryId != null) {
            where.append(" and factory_id = :factoryId");
            params.addValue("factoryId", factoryId);
        }
        if (active != null) {
            where.append(" and active = :active");
            params.addValue("active", active);
        }
        Long total = named.queryForObject("select count(*) from org.shift" + where, params, Long.class);
        int safePage = Math.max(page, 0), safeSize = Math.min(Math.max(size, 1), 200);
        params.addValue("limit", safeSize).addValue("offset", (long) safePage * safeSize);
        List<ShiftResponse> rows = named.query("""
                select id, factory_id, code, name, start_time, end_time, break_minutes, crosses_midnight, active, version
                  from org.shift""" + where + " order by code limit :limit offset :offset", params,
                (rs, n) -> mapShift(rs));
        return new PagedItems<>(rows, total == null ? 0L : total);
    }

    ShiftResponse createShift(ShiftCreateRequest req) {
        requireFactoryAccess(req.factoryId());
        ensureFactoryExists(req.factoryId());
        boolean crosses = Boolean.TRUE.equals(req.crossesMidnight());
        validateShiftHours(req.startTime(), req.endTime(), crosses);
        int breakMinutes = req.breakMinutes() == null ? 0 : req.breakMinutes();
        UUID id = UUID.randomUUID(), me = currentStaff();
        try {
            jdbc.update("""
                    insert into org.shift(id, factory_id, code, name, start_time, end_time, break_minutes, crosses_midnight, created_by, updated_by)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                    id, req.factoryId(), req.code().trim().toUpperCase(), req.name().trim(),
                    Time.valueOf(req.startTime()), Time.valueOf(req.endTime()), breakMinutes, crosses, me, me);
        } catch (DuplicateKeyException e) {
            throw new ConflictException("SHIFT_DUPLICATE_CODE", "Shift code " + req.code().trim().toUpperCase() + " already exists in this factory");
        }
        ShiftResponse created = loadShift(id);
        audit.record("SHIFT_CREATED", "shift", id, req.factoryId(), null, created);
        return created;
    }

    ShiftResponse updateShift(UUID id, ShiftUpdateRequest req) {
        ShiftResponse before = loadShiftForUpdate(id);
        requireFactoryAccess(before.factoryId());
        boolean crosses = req.crossesMidnight() != null ? req.crossesMidnight() : before.crossesMidnight();
        validateShiftHours(req.startTime(), req.endTime(), crosses);
        int breakMinutes = req.breakMinutes() == null ? before.breakMinutes() : req.breakMinutes();
        boolean active = req.active() == null ? before.active() : req.active();
        if (req.version() != null && req.version() != before.version()) {
            throw new ConflictException("CONCURRENT_MODIFICATION", "Shift was modified by another user; reload and try again");
        }
        jdbc.update("""
                update org.shift
                   set name = ?, start_time = ?, end_time = ?, break_minutes = ?, crosses_midnight = ?, active = ?,
                       updated_by = ?, updated_at = now(), version = version + 1
                 where id = ?""",
                req.name().trim(), Time.valueOf(req.startTime()), Time.valueOf(req.endTime()), breakMinutes, crosses, active, currentStaff(), id);
        ShiftResponse after = loadShift(id);
        audit.record("SHIFT_UPDATED", "shift", id, before.factoryId(), before, after);
        return after;
    }

    // ------------------------------------------------------------ Shift calendar
    @Transactional(readOnly = true)
    PagedItems<ShiftCalendarResponse> listCalendar(UUID factoryId, LocalDate from, LocalDate to, int page, int size) {
        Set<UUID> visible = scope.current().factoryIds(VIEW);
        if (visible.isEmpty()) return new PagedItems<>(List.of(), 0);
        if (factoryId != null && !visible.contains(factoryId)) {
            throw new NotFoundException("Factory not found");
        }
        StringBuilder where = new StringBuilder(" where c.factory_id in (:factoryIds)");
        MapSqlParameterSource params = new MapSqlParameterSource("factoryIds", visible);
        if (factoryId != null) {
            where.append(" and c.factory_id = :factoryId");
            params.addValue("factoryId", factoryId);
        }
        if (from != null) {
            where.append(" and c.shift_date >= :fromDate");
            params.addValue("fromDate", Date.valueOf(from));
        }
        if (to != null) {
            where.append(" and c.shift_date <= :toDate");
            params.addValue("toDate", Date.valueOf(to));
        }
        Long total = named.queryForObject("select count(*) from org.shift_calendar c" + where, params, Long.class);
        int safePage = Math.max(page, 0), safeSize = Math.min(Math.max(size, 1), 200);
        params.addValue("limit", safeSize).addValue("offset", (long) safePage * safeSize);
        List<ShiftCalendarResponse> rows = named.query("""
                select c.id, c.factory_id, c.shift_date, c.shift_id, s.code shift_code, s.name shift_name, c.is_working, c.note
                  from org.shift_calendar c
                  join org.shift s on s.id = c.shift_id""" + where + " order by c.shift_date desc, s.code limit :limit offset :offset",
                params, (rs, n) -> new ShiftCalendarResponse(rs.getObject("id", UUID.class), rs.getObject("factory_id", UUID.class),
                        rs.getDate("shift_date").toLocalDate(), rs.getObject("shift_id", UUID.class),
                        rs.getString("shift_code"), rs.getString("shift_name"), rs.getBoolean("is_working"), rs.getString("note")));
        return new PagedItems<>(rows, total == null ? 0L : total);
    }

    ShiftCalendarResponse upsertCalendar(ShiftCalendarRequest req) {
        requireFactoryAccess(req.factoryId());
        ensureFactoryExists(req.factoryId());
        ShiftResponse shift = loadShift(req.shiftId());
        if (!shift.factoryId().equals(req.factoryId())) {
            throw new BusinessRuleException("SHIFT_FACTORY_MISMATCH", "Shift does not belong to the target factory");
        }
        boolean working = req.isWorking() == null || req.isWorking();
        UUID me = currentStaff();
        UUID id = jdbc.queryForObject("""
                insert into org.shift_calendar(factory_id, shift_date, shift_id, is_working, note, created_by, updated_by)
                values (?, ?, ?, ?, ?, ?, ?)
                on conflict (factory_id, shift_date, shift_id)
                do update set is_working = excluded.is_working, note = excluded.note, updated_by = excluded.updated_by, updated_at = now()
                returning id""", UUID.class,
                req.factoryId(), Date.valueOf(req.shiftDate()), req.shiftId(), working, blankToNull(req.note()), me, me);
        ShiftCalendarResponse res = new ShiftCalendarResponse(id, req.factoryId(), req.shiftDate(), req.shiftId(),
                shift.code(), shift.name(), working, blankToNull(req.note()));
        audit.record("SHIFT_CALENDAR_UPSERTED", "shift_calendar", id, req.factoryId(), null, res);
        return res;
    }

    // ------------------------------------------------------------ Workstation shift assignments
    @Transactional(readOnly = true)
    PagedItems<WorkstationShiftResponse> listWorkstationShifts(UUID factoryId, UUID workstationId, Boolean active, int page, int size) {
        Set<UUID> visible = scope.current().factoryIds(VIEW);
        if (visible.isEmpty()) return new PagedItems<>(List.of(), 0);
        if (factoryId != null && !visible.contains(factoryId)) {
            throw new NotFoundException("Factory not found");
        }
        StringBuilder where = new StringBuilder(" where w.factory_id in (:factoryIds)");
        MapSqlParameterSource params = new MapSqlParameterSource("factoryIds", visible);
        if (factoryId != null) {
            where.append(" and w.factory_id = :factoryId");
            params.addValue("factoryId", factoryId);
        }
        if (workstationId != null) {
            where.append(" and ws.workstation_id = :workstationId");
            params.addValue("workstationId", workstationId);
        }
        if (active != null) {
            where.append(" and ws.active = :active");
            params.addValue("active", active);
        }
        Long total = named.queryForObject("""
                select count(*) from org.workstation_shift ws join org.workstation w on w.id = ws.workstation_id""" + where, params, Long.class);
        int safePage = Math.max(page, 0), safeSize = Math.min(Math.max(size, 1), 200);
        params.addValue("limit", safeSize).addValue("offset", (long) safePage * safeSize);
        List<WorkstationShiftResponse> rows = named.query("""
                select ws.id, w.factory_id, ws.workstation_id, w.code ws_code, w.name ws_name,
                       ws.shift_id, s.code s_code, s.name s_name, ws.effective_from, ws.effective_to, ws.active
                  from org.workstation_shift ws
                  join org.workstation w on w.id = ws.workstation_id
                  join org.shift s on s.id = ws.shift_id""" + where + " order by w.code, ws.effective_from desc limit :limit offset :offset",
                params, (rs, n) -> mapWorkstationShift(rs));
        return new PagedItems<>(rows, total == null ? 0L : total);
    }

    WorkstationShiftResponse assignWorkstationShift(WorkstationShiftRequest req) {
        if (req.effectiveTo() != null && req.effectiveTo().isBefore(req.effectiveFrom())) {
            throw new BusinessRuleException("INVALID_EFFECTIVE_RANGE", "effectiveTo must be on or after effectiveFrom");
        }
        UUID wsFactoryId;
        try {
            wsFactoryId = jdbc.queryForObject("select factory_id from org.workstation where id = ?", UUID.class, req.workstationId());
        } catch (EmptyResultDataAccessException e) {
            throw new NotFoundException("Workstation not found");
        }
        requireFactoryAccess(wsFactoryId);
        ShiftResponse shift = loadShift(req.shiftId());
        if (!shift.factoryId().equals(wsFactoryId)) {
            throw new BusinessRuleException("SHIFT_FACTORY_MISMATCH", "Shift and workstation belong to different factories");
        }
        UUID id = UUID.randomUUID(), me = currentStaff();
        try {
            jdbc.update("""
                    insert into org.workstation_shift(id, workstation_id, shift_id, effective_from, effective_to, created_by, updated_by)
                    values (?, ?, ?, ?, ?, ?, ?)""",
                    id, req.workstationId(), req.shiftId(), Date.valueOf(req.effectiveFrom()),
                    req.effectiveTo() == null ? null : Date.valueOf(req.effectiveTo()), me, me);
        } catch (DuplicateKeyException e) {
            throw new ConflictException("WORKSTATION_SHIFT_CONFLICT", "Workstation already has this shift starting on " + req.effectiveFrom());
        }
        WorkstationShiftResponse res = loadWorkstationShift(id);
        audit.record("WORKSTATION_SHIFT_ASSIGNED", "workstation_shift", id, wsFactoryId, null, res);
        return res;
    }

    WorkstationShiftResponse deactivateWorkstationShift(UUID id) {
        WorkstationShiftResponse existing = loadWorkstationShift(id);
        requireFactoryAccess(existing.factoryId());
        jdbc.update("update org.workstation_shift set active = false, updated_by = ?, updated_at = now() where id = ?",
                currentStaff(), id);
        WorkstationShiftResponse after = loadWorkstationShift(id);
        audit.record("WORKSTATION_SHIFT_DEACTIVATED", "workstation_shift", id, existing.factoryId(), existing, after);
        return after;
    }

    // ------------------------------------------------------------ Helpers
    private void requireFactoryAccess(UUID factoryId) {
        ScopeContext ctx = scope.current();
        if (!ctx.can(VIEW, factoryId)) throw new NotFoundException("Factory not found");
        if (!ctx.can(MANAGE, factoryId)) throw new AccessDeniedException("Missing SHIFT_MANAGE for this factory");
    }

    private void ensureFactoryExists(UUID factoryId) {
        Integer n = jdbc.queryForObject("select count(*) from org.factory where id = ?", Integer.class, factoryId);
        if (n == null || n == 0) throw new NotFoundException("Factory not found");
    }

    static void validateShiftHours(LocalTime start, LocalTime end, boolean crossesMidnight) {
        if (start.equals(end)) {
            throw new BusinessRuleException("INVALID_SHIFT_HOURS", "Shift startTime and endTime cannot be identical");
        }
        if (!crossesMidnight && !end.isAfter(start)) {
            throw new BusinessRuleException("INVALID_SHIFT_HOURS", "endTime must be after startTime unless crossesMidnight is true");
        }
        if (crossesMidnight && !start.isAfter(end)) {
            throw new BusinessRuleException("INVALID_SHIFT_HOURS", "When crossesMidnight is true, startTime must be later in the day than endTime");
        }
    }

    private ShiftResponse loadShift(UUID id) {
        try {
            ShiftResponse s = jdbc.queryForObject("""
                    select id, factory_id, code, name, start_time, end_time, break_minutes, crosses_midnight, active, version
                      from org.shift where id = ?""", (rs, n) -> mapShift(rs), id);
            if (!scope.current().can(VIEW, s.factoryId())) throw new NotFoundException("Shift not found");
            return s;
        } catch (EmptyResultDataAccessException e) {
            throw new NotFoundException("Shift not found");
        }
    }

    private ShiftResponse loadShiftForUpdate(UUID id) {
        try {
            ShiftResponse s = jdbc.queryForObject("""
                    select id, factory_id, code, name, start_time, end_time, break_minutes, crosses_midnight, active, version
                      from org.shift where id = ? for update""", (rs, n) -> mapShift(rs), id);
            if (!scope.current().can(VIEW, s.factoryId())) throw new NotFoundException("Shift not found");
            return s;
        } catch (EmptyResultDataAccessException e) {
            throw new NotFoundException("Shift not found");
        }
    }

    private WorkstationShiftResponse loadWorkstationShift(UUID id) {
        try {
            WorkstationShiftResponse row = jdbc.queryForObject("""
                    select ws.id, w.factory_id, ws.workstation_id, w.code ws_code, w.name ws_name,
                           ws.shift_id, s.code s_code, s.name s_name, ws.effective_from, ws.effective_to, ws.active
                      from org.workstation_shift ws
                      join org.workstation w on w.id = ws.workstation_id
                      join org.shift s on s.id = ws.shift_id
                     where ws.id = ?""", (rs, n) -> mapWorkstationShift(rs), id);
            if (!scope.current().can(VIEW, row.factoryId())) throw new NotFoundException("Workstation shift not found");
            return row;
        } catch (EmptyResultDataAccessException e) {
            throw new NotFoundException("Workstation shift not found");
        }
    }

    private static ShiftResponse mapShift(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new ShiftResponse(
                rs.getObject("id", UUID.class),
                rs.getObject("factory_id", UUID.class),
                rs.getString("code"),
                rs.getString("name"),
                rs.getTime("start_time").toLocalTime(),
                rs.getTime("end_time").toLocalTime(),
                rs.getInt("break_minutes"),
                rs.getBoolean("crosses_midnight"),
                rs.getBoolean("active"),
                rs.getLong("version"));
    }

    private static WorkstationShiftResponse mapWorkstationShift(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new WorkstationShiftResponse(
                rs.getObject("id", UUID.class),
                rs.getObject("factory_id", UUID.class),
                rs.getObject("workstation_id", UUID.class),
                rs.getString("ws_code"),
                rs.getString("ws_name"),
                rs.getObject("shift_id", UUID.class),
                rs.getString("s_code"),
                rs.getString("s_name"),
                rs.getDate("effective_from").toLocalDate(),
                rs.getDate("effective_to") == null ? null : rs.getDate("effective_to").toLocalDate(),
                rs.getBoolean("active"));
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
