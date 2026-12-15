package com.pms.bom;

import com.pms.approval.ApprovalService;
import com.pms.approval.ApprovalSubmitCommand;
import com.pms.item.ItemInfo;
import com.pms.item.ItemQuery;
import com.pms.item.UomService;
import com.pms.platform.audit.AuditService;
import com.pms.platform.audit.AuditablePrincipal;
import com.pms.platform.scope.ScopeGuard;
import com.pms.platform.web.BusinessRuleException;
import com.pms.platform.web.ConflictException;
import com.pms.platform.web.NotFoundException;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Bills of material. One global BOM per manufactured item; versions go DRAFT → IN_REVIEW → APPROVED → SUPERSEDED/RETIRED.
 * Only the author edits/submits/discards a draft; the approver can never be the submitter. Approved versions are frozen
 * (this service refuses to touch them and a database trigger backs that up).
 */
@Service
@Transactional
class BomService {

    private static final String MANAGE = "BOM_MANAGE", APPROVE = "BOM_APPROVE";
    private static final Set<String> MANUFACTURED_KINDS = Set.of("FINISHED_GOOD", "SEMI_FINISHED");
    private static final Set<String> ISSUE_METHODS = Set.of("MANUAL", "BACKFLUSH");

    private final JdbcTemplate jdbc;
    private final ItemQuery items;
    private final UomService uoms;
    private final ScopeGuard scope;
    private final AuditService audit;
    private final Clock clock;
    private final ApprovalService approvals;

    BomService(JdbcTemplate jdbc, ItemQuery items, UomService uoms, ScopeGuard scope, AuditService audit, Clock clock,
               ApprovalService approvals) {
        this.jdbc = jdbc;
        this.items = items;
        this.uoms = uoms;
        this.scope = scope;
        this.audit = audit;
        this.clock = clock;
        this.approvals = approvals;
    }

    // ------------------------------------------------------------ queries
    @Transactional(readOnly = true)
    List<BomSummary> list(String q, UUID itemId) {
        StringBuilder sql = new StringBuilder("""
                select b.id, b.item_id, i.code, i.name, b.status, cv.version_no current_no, ov.version_no open_no, ov.status open_status
                  from bom.bom b join item.item i on i.id = b.item_id
                  left join bom.bom_version cv on cv.id = b.current_version_id
                  left join bom.bom_version ov on ov.bom_id = b.id and ov.status in ('DRAFT','IN_REVIEW')
                 where 1 = 1""");
        List<Object> args = new ArrayList<>();
        if (q != null && !q.isBlank()) {
            sql.append(" and (i.code ilike ? or i.name ilike ?)");
            String like = "%" + q.trim() + "%";
            args.add(like);
            args.add(like);
        }
        if (itemId != null) {
            sql.append(" and b.item_id = ?");
            args.add(itemId);
        }
        sql.append(" order by i.code");
        return jdbc.query(sql.toString(), (rs, n) -> new BomSummary(rs.getObject("id", UUID.class), rs.getObject("item_id", UUID.class),
                rs.getString("code"), rs.getString("name"), rs.getString("status"), (Integer) rs.getObject("current_no"),
                (Integer) rs.getObject("open_no"), rs.getString("open_status")), args.toArray());
    }

    @Transactional(readOnly = true)
    BomResponse get(UUID id) {
        return toBomResponse(id);
    }

    @Transactional(readOnly = true)
    BomVersionResponse version(UUID bomId, int no) {
        return toResponse(loadVersion(bomId, no, false));
    }

    @Transactional(readOnly = true)
    BomDiffResponse diff(UUID bomId, int from, int to) {
        VersionRow a = loadVersion(bomId, from, false), b = loadVersion(bomId, to, false);
        Map<UUID, BomLineResponse> before = byComponent(lines(a.id())), after = byComponent(lines(b.id()));
        List<BomLineResponse> added = new ArrayList<>(), removed = new ArrayList<>();
        List<ChangedLine> changed = new ArrayList<>();
        after.forEach((component, line) -> {
            BomLineResponse old = before.get(component);
            if (old == null) added.add(line);
            else if (!sameContent(old, line)) changed.add(new ChangedLine(component, line.componentCode(), old, line));
        });
        before.forEach((component, line) -> {
            if (!after.containsKey(component)) removed.add(line);
        });
        boolean header = a.baseQty().compareTo(b.baseQty()) != 0 || !a.baseUom().equals(b.baseUom()) || a.yieldPct().compareTo(b.yieldPct()) != 0;
        return new BomDiffResponse(from, to, header, added, removed, changed);
    }

    // ------------------------------------------------------------ commands
    BomVersionResponse create(CreateBomRequest req) {
        requireOrgWide(MANAGE);
        ItemInfo item = items.find(req.itemId()).orElseThrow(() -> new NotFoundException("Item not found"));
        if (!item.active()) throw new BusinessRuleException("Item " + item.code() + " is inactive");
        if (!MANUFACTURED_KINDS.contains(item.kind())) {
            throw new BusinessRuleException("Item " + item.code() + " is " + item.kind() + "; only finished or semi-finished goods have a BOM");
        }
        Integer existing = jdbc.queryForObject("select count(*) from bom.bom where item_id = ?", Integer.class, item.id());
        if (existing != null && existing > 0) throw new ConflictException("Item " + item.code() + " already has a BOM; add a new version to it");
        validateContent(item, req.content());
        UUID bomId = UUID.randomUUID(), versionId = UUID.randomUUID();
        UUID me = currentStaff();
        jdbc.update("insert into bom.bom(id, item_id, created_by, updated_by) values (?, ?, ?, ?)", bomId, item.id(), me, me);
        insertVersion(versionId, bomId, 1, req.content(), me);
        insertLines(versionId, req.content().lines());
        BomVersionResponse res = toResponse(loadVersion(bomId, 1, false));
        audit.record("BOM_CREATED", "bom", bomId, null, null, res);
        return res;
    }

    BomVersionResponse newVersion(UUID bomId) {
        requireOrgWide(MANAGE);
        lockBom(bomId);
        Integer open = jdbc.queryForObject("select count(*) from bom.bom_version where bom_id = ? and status in ('DRAFT','IN_REVIEW')", Integer.class, bomId);
        if (open != null && open > 0) throw new ConflictException("This BOM already has a version being drafted or reviewed");
        VersionRow latest = jdbc.queryForObject("select * from bom.bom_version where bom_id = ? order by version_no desc limit 1", this::mapVersion, bomId);
        UUID me = currentStaff(), versionId = UUID.randomUUID();
        int no = latest.versionNo() + 1;
        jdbc.update("""
                insert into bom.bom_version(id, bom_id, version_no, base_qty, base_uom, yield_pct, created_by, updated_by)
                values (?, ?, ?, ?, ?, ?, ?, ?)""", versionId, bomId, no, latest.baseQty(), latest.baseUom(), latest.yieldPct(), me, me);
        jdbc.update("""
                insert into bom.bom_line(bom_version_id, line_no, component_item_id, qty_per_base, uom, scrap_pct, issue_method, is_optional, note)
                select ?, line_no, component_item_id, qty_per_base, uom, scrap_pct, issue_method, is_optional, note
                  from bom.bom_line where bom_version_id = ?""", versionId, latest.id());
        BomVersionResponse res = toResponse(loadVersion(bomId, no, false));
        audit.record("BOM_VERSION_CREATED", "bom_version", versionId, null, null, res);
        return res;
    }

    BomVersionResponse update(UUID bomId, int no, BomVersionRequest req) {
        requireOrgWide(MANAGE);
        VersionRow v = loadVersion(bomId, no, true);
        requireCreator(v);
        requireStatus(v, "DRAFT", "Only a draft can be edited");
        if (req.version() == null || req.version() != v.version()) {
            throw new ConflictException("The version was changed by someone else; reload and try again");
        }
        validateContent(headerItem(bomId), req);
        BomVersionResponse before = toResponse(v);
        jdbc.update("""
                update bom.bom_version set base_qty = ?, base_uom = ?, yield_pct = ?, change_note = ?, updated_by = ?, updated_at = now(), version = version + 1
                 where id = ?""", req.baseQty(), req.baseUom().trim().toUpperCase(), yieldOf(req), blankToNull(req.changeNote()), currentStaff(), v.id());
        jdbc.update("delete from bom.bom_line where bom_version_id = ?", v.id());
        insertLines(v.id(), req.lines());
        BomVersionResponse res = toResponse(loadVersion(bomId, no, false));
        audit.record("BOM_VERSION_UPDATED", "bom_version", v.id(), null, before, res);
        return res;
    }

    void discard(UUID bomId, int no) {
        requireOrgWide(MANAGE);
        VersionRow v = loadVersion(bomId, no, true);
        requireCreator(v);
        requireStatus(v, "DRAFT", "Only a draft can be discarded");
        BomVersionResponse before = toResponse(v);
        jdbc.update("delete from bom.bom_line where bom_version_id = ?", v.id());
        jdbc.update("delete from bom.bom_version where id = ?", v.id());
        Integer left = jdbc.queryForObject("select count(*) from bom.bom_version where bom_id = ?", Integer.class, bomId);
        if (left != null && left == 0) jdbc.update("delete from bom.bom where id = ?", bomId);
        audit.record("BOM_VERSION_DISCARDED", "bom_version", v.id(), null, before, null);
    }

    BomVersionResponse submit(UUID bomId, int no) {
        requireOrgWide(MANAGE);
        VersionRow v = loadVersion(bomId, no, true);
        requireCreator(v);
        requireStatus(v, "DRAFT", "Only a draft can be submitted");
        validateStored(v);
        jdbc.update("update bom.bom_version set status = 'IN_REVIEW', submitted_by = ?, decision_note = null, decided_at = null, updated_by = ?, updated_at = now(), version = version + 1 where id = ?",
                currentStaff(), currentStaff(), v.id());
        BomVersionResponse res = toResponse(loadVersion(bomId, no, false));
        audit.record("BOM_VERSION_SUBMITTED", "bom_version", v.id(), null, null, res);
        approvals.submit(new ApprovalSubmitCommand(
                "BOM_VERSION", v.id(), "BOM v" + res.versionNo(), null, null, currentStaff(),
                Map.of("line_count", res.lines().size()), null));
        return toResponse(loadVersion(bomId, no, false));
    }

    BomVersionResponse approve(UUID bomId, int no, String note) {
        requireOrgWide(APPROVE);
        lockBom(bomId);
        VersionRow v = loadVersion(bomId, no, true);
        requireStatus(v, "IN_REVIEW", "Only a version in review can be approved");
        approvals.approveByDocument("BOM_VERSION", v.id(), note, "WEB", null);
        return toResponse(loadVersion(bomId, no, false));
    }

    BomVersionResponse reject(UUID bomId, int no, String note) {
        requireOrgWide(APPROVE);
        VersionRow v = loadVersion(bomId, no, true);
        requireStatus(v, "IN_REVIEW", "Only a version in review can be rejected");
        approvals.rejectByDocument("BOM_VERSION", v.id(), note, "WEB", null);
        return toResponse(loadVersion(bomId, no, false));
    }

    void completeApproval(UUID versionId, UUID decidedBy, String note) {
        VersionRow v = loadVersionById(versionId, true);
        lockBom(v.bomId());
        requireStatus(v, "IN_REVIEW", "Only a version in review can be approved");
        validateStored(v);
        checkNoCycle(headerItem(v.bomId()).id(), lines(v.id()));
        Instant now = Instant.now(clock);
        jdbc.update("update bom.bom_version set status = 'SUPERSEDED', updated_by = ?, updated_at = now(), version = version + 1 where bom_id = ? and status = 'APPROVED'",
                decidedBy, v.bomId());
        jdbc.update("""
                update bom.bom_version set status = 'APPROVED', approved_by = ?, decided_at = ?, decision_note = ?, updated_by = ?, updated_at = now(), version = version + 1
                 where id = ?""", decidedBy, Timestamp.from(now), blankToNull(note), decidedBy, v.id());
        jdbc.update("update bom.bom set current_version_id = ?, status = 'ACTIVE', updated_by = ?, updated_at = now(), version = version + 1 where id = ?", v.id(), decidedBy, v.bomId());
        BomVersionResponse res = toResponse(loadVersion(v.bomId(), v.versionNo(), false));
        audit.record("BOM_VERSION_APPROVED", "bom_version", v.id(), null, null, res);
    }

    void completeRejection(UUID versionId, UUID decidedBy, String reason) {
        VersionRow v = loadVersionById(versionId, true);
        requireStatus(v, "IN_REVIEW", "Only a version in review can be rejected");
        jdbc.update("update bom.bom_version set status = 'DRAFT', decision_note = ?, decided_at = ?, approved_by = ?, updated_by = ?, updated_at = now(), version = version + 1 where id = ?",
                reason.trim(), Timestamp.from(Instant.now(clock)), decidedBy, decidedBy, v.id());
        BomVersionResponse res = toResponse(loadVersion(v.bomId(), v.versionNo(), false));
        audit.record("BOM_VERSION_REJECTED", "bom_version", v.id(), null, null, res);
    }

    void completeCancellation(UUID versionId, UUID actorId) {
        VersionRow v = loadVersionById(versionId, true);
        if (!"IN_REVIEW".equals(v.status())) {
            return;
        }
        jdbc.update("update bom.bom_version set status = 'DRAFT', updated_by = ?, updated_at = now(), version = version + 1 where id = ?",
                actorId, v.id());
    }

    BomVersionResponse retire(UUID bomId, int no, String note) {
        requireOrgWide(APPROVE);
        lockBom(bomId);
        VersionRow v = loadVersion(bomId, no, true);
        requireStatus(v, "APPROVED", "Only the approved version can be retired");
        jdbc.update("update bom.bom set current_version_id = null, updated_by = ?, updated_at = now(), version = version + 1 where id = ?", currentStaff(), bomId);
        jdbc.update("update bom.bom_version set status = 'RETIRED', decision_note = ?, decided_at = ?, updated_by = ?, updated_at = now(), version = version + 1 where id = ?",
                blankToNull(note), Timestamp.from(Instant.now(clock)), currentStaff(), v.id());
        BomVersionResponse res = toResponse(loadVersion(bomId, no, false));
        audit.record("BOM_VERSION_RETIRED", "bom_version", v.id(), null, null, res);
        return res;
    }

    // ------------------------------------------------------------ rules
    private void requireOrgWide(String permission) {
        if (!scope.orgWide(permission)) throw new AccessDeniedException("Organization-wide " + permission + " required");
    }

    private void requireCreator(VersionRow v) {
        if (!currentStaff().equals(v.createdBy())) throw new AccessDeniedException("Only the person who created this version can do this");
    }

    private static void requireStatus(VersionRow v, String expected, String message) {
        if (!v.status().equals(expected)) throw new ConflictException(message + " (current status: " + v.status() + ")");
    }

    private void validateStored(VersionRow v) {
        BomVersionRequest content = new BomVersionRequest(v.baseQty(), v.baseUom(), v.yieldPct(), v.changeNote(),
                lines(v.id()).stream().map(l -> new BomLineRequest(l.componentItemId(), l.qtyPerBase(), l.uom(), l.scrapPct(), l.issueMethod(), l.optional(), l.note())).toList(),
                v.version());
        validateContent(headerItem(v.bomId()), content);
    }

    /** Same checks at save, submit and approve, so a component deactivated in between blocks approval. */
    private void validateContent(ItemInfo header, BomVersionRequest req) {
        if (req.baseQty().signum() <= 0) throw new BusinessRuleException("Base quantity must be greater than zero");
        BigDecimal y = yieldOf(req);
        if (y.signum() <= 0 || y.compareTo(BigDecimal.valueOf(100)) > 0) throw new BusinessRuleException("Yield must be above 0 and at most 100");
        convertible(header.id(), req.baseUom().trim().toUpperCase(), header.baseUom(), "Base unit");
        if (req.lines() == null || req.lines().isEmpty()) throw new BusinessRuleException("A BOM needs at least one component line");
        Set<UUID> seen = new HashSet<>();
        int no = 1;
        for (BomLineRequest l : req.lines()) {
            String prefix = "Line " + no++ + ": ";
            if (l.componentItemId().equals(header.id())) throw new BusinessRuleException(prefix + "an item cannot be its own component");
            if (!seen.add(l.componentItemId())) throw new BusinessRuleException(prefix + "component is listed twice");
            ItemInfo c = items.find(l.componentItemId()).orElseThrow(() -> new BusinessRuleException(prefix + "component item not found"));
            if (!c.active()) throw new BusinessRuleException(prefix + "component " + c.code() + " is inactive");
            if ("BY_PRODUCT".equals(c.kind())) throw new BusinessRuleException(prefix + "a by-product cannot be a component");
            if (l.qtyPerBase().signum() <= 0) throw new BusinessRuleException(prefix + "quantity must be greater than zero");
            BigDecimal scrap = l.scrapPct() == null ? BigDecimal.ZERO : l.scrapPct();
            if (scrap.signum() < 0 || scrap.compareTo(BigDecimal.valueOf(100)) >= 0) throw new BusinessRuleException(prefix + "scrap must be from 0 up to (not including) 100");
            if (l.issueMethod() != null && !ISSUE_METHODS.contains(l.issueMethod().trim().toUpperCase())) throw new BusinessRuleException(prefix + "invalid issue method " + l.issueMethod());
            convertible(c.id(), l.uom().trim().toUpperCase(), c.baseUom(), prefix + "unit");
        }
    }

    private void convertible(UUID itemId, String from, String to, String what) {
        try {
            uoms.factor(itemId, from, to);
        } catch (BusinessRuleException e) {
            throw new BusinessRuleException(what + " " + from + " cannot be converted to the item's base unit " + to);
        }
    }

    /** Walks approved BOMs below the candidate lines; reaching the header item again is a cycle. */
    private void checkNoCycle(UUID headerItemId, List<BomLineResponse> candidateLines) {
        Deque<UUID> work = new ArrayDeque<>();
        Map<UUID, UUID> via = new HashMap<>();
        for (BomLineResponse l : candidateLines) {
            work.add(l.componentItemId());
            via.put(l.componentItemId(), l.componentItemId());
        }
        Set<UUID> visited = new HashSet<>();
        while (!work.isEmpty()) {
            UUID item = work.poll();
            if (item.equals(headerItemId)) {
                throw new BusinessRuleException("Cycle: " + codeOf(via.get(item)) + " (directly or through its own BOM) contains " + codeOf(headerItemId));
            }
            if (!visited.add(item)) continue;
            for (UUID child : jdbc.queryForList("""
                    select l.component_item_id from bom.bom b join bom.bom_line l on l.bom_version_id = b.current_version_id
                     where b.item_id = ?""", UUID.class, item)) {
                via.putIfAbsent(child, via.get(item));
                work.add(child);
            }
        }
    }

    private String codeOf(UUID itemId) {
        return items.find(itemId).map(ItemInfo::code).orElse(itemId.toString());
    }

    // ------------------------------------------------------------ persistence helpers
    private record VersionRow(UUID id, UUID bomId, int versionNo, String status, BigDecimal baseQty, String baseUom, BigDecimal yieldPct,
                              String changeNote, UUID createdBy, UUID submittedBy, UUID approvedBy, Instant decidedAt, String decisionNote, long version) { }

    private VersionRow mapVersion(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        Timestamp decided = rs.getTimestamp("decided_at");
        return new VersionRow(rs.getObject("id", UUID.class), rs.getObject("bom_id", UUID.class), rs.getInt("version_no"), rs.getString("status"),
                rs.getBigDecimal("base_qty"), rs.getString("base_uom"), rs.getBigDecimal("yield_pct"), rs.getString("change_note"),
                rs.getObject("created_by", UUID.class), rs.getObject("submitted_by", UUID.class), rs.getObject("approved_by", UUID.class),
                decided == null ? null : decided.toInstant(), rs.getString("decision_note"), rs.getLong("version"));
    }

    private VersionRow loadVersion(UUID bomId, int no, boolean lock) {
        try {
            return jdbc.queryForObject("select * from bom.bom_version where bom_id = ? and version_no = ?" + (lock ? " for update" : ""), this::mapVersion, bomId, no);
        } catch (EmptyResultDataAccessException e) {
            throw new NotFoundException("BOM version not found");
        }
    }

    private VersionRow loadVersionById(UUID versionId, boolean lock) {
        try {
            return jdbc.queryForObject("select * from bom.bom_version where id = ?" + (lock ? " for update" : ""), this::mapVersion, versionId);
        } catch (EmptyResultDataAccessException e) {
            throw new NotFoundException("BOM version not found");
        }
    }

    private void lockBom(UUID bomId) {
        try {
            jdbc.queryForObject("select id from bom.bom where id = ? for update", UUID.class, bomId);
        } catch (EmptyResultDataAccessException e) {
            throw new NotFoundException("BOM not found");
        }
    }

    private ItemInfo headerItem(UUID bomId) {
        try {
            UUID itemId = jdbc.queryForObject("select item_id from bom.bom where id = ?", UUID.class, bomId);
            return items.find(itemId).orElseThrow(() -> new NotFoundException("Item not found"));
        } catch (EmptyResultDataAccessException e) {
            throw new NotFoundException("BOM not found");
        }
    }

    private void insertVersion(UUID id, UUID bomId, int no, BomVersionRequest req, UUID me) {
        jdbc.update("""
                insert into bom.bom_version(id, bom_id, version_no, base_qty, base_uom, yield_pct, change_note, created_by, updated_by)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?)""", id, bomId, no, req.baseQty(), req.baseUom().trim().toUpperCase(), yieldOf(req), blankToNull(req.changeNote()), me, me);
    }

    private void insertLines(UUID versionId, List<BomLineRequest> lines) {
        int no = 1;
        for (BomLineRequest l : lines) {
            jdbc.update("""
                    insert into bom.bom_line(bom_version_id, line_no, component_item_id, qty_per_base, uom, scrap_pct, issue_method, is_optional, note)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?)""", versionId, no++, l.componentItemId(), l.qtyPerBase(), l.uom().trim().toUpperCase(),
                    l.scrapPct() == null ? BigDecimal.ZERO : l.scrapPct(), l.issueMethod() == null ? "MANUAL" : l.issueMethod().trim().toUpperCase(),
                    l.optional() != null && l.optional(), blankToNull(l.note()));
        }
    }

    private List<BomLineResponse> lines(UUID versionId) {
        return jdbc.query("""
                select l.line_no, l.component_item_id, i.code, i.name, l.qty_per_base, l.uom, l.scrap_pct, l.issue_method, l.is_optional, l.note
                  from bom.bom_line l join item.item i on i.id = l.component_item_id where l.bom_version_id = ? order by l.line_no""",
                (rs, n) -> new BomLineResponse(rs.getInt("line_no"), rs.getObject("component_item_id", UUID.class), rs.getString("code"), rs.getString("name"),
                        rs.getBigDecimal("qty_per_base"), rs.getString("uom"), rs.getBigDecimal("scrap_pct"), rs.getString("issue_method"),
                        rs.getBoolean("is_optional"), rs.getString("note")), versionId);
    }

    private BomVersionResponse toResponse(VersionRow v) {
        return new BomVersionResponse(v.id(), v.bomId(), v.versionNo(), v.status(), v.baseQty(), v.baseUom(), v.yieldPct(), v.changeNote(), v.createdBy(),
                v.submittedBy(), v.approvedBy(), v.decidedAt(), v.decisionNote(), v.version(), lines(v.id()));
    }

    private BomResponse toBomResponse(UUID id) {
        try {
            Map<String, Object> b = jdbc.queryForMap("""
                    select b.item_id, i.code, i.name, b.status, b.current_version_id, cv.version_no current_no
                      from bom.bom b join item.item i on i.id = b.item_id left join bom.bom_version cv on cv.id = b.current_version_id where b.id = ?""", id);
            List<BomVersionSummary> versions = jdbc.query("""
                    select id, version_no, status, created_by, created_at, decided_at, change_note from bom.bom_version where bom_id = ? order by version_no desc""",
                    (rs, n) -> new BomVersionSummary(rs.getObject("id", UUID.class), rs.getInt("version_no"), rs.getString("status"), rs.getObject("created_by", UUID.class),
                            rs.getTimestamp("created_at").toInstant(), rs.getTimestamp("decided_at") == null ? null : rs.getTimestamp("decided_at").toInstant(),
                            rs.getString("change_note")), id);
            return new BomResponse(id, (UUID) b.get("item_id"), (String) b.get("code"), (String) b.get("name"), (String) b.get("status"),
                    (UUID) b.get("current_version_id"), (Integer) b.get("current_no"), versions);
        } catch (EmptyResultDataAccessException e) {
            throw new NotFoundException("BOM not found");
        }
    }

    private static Map<UUID, BomLineResponse> byComponent(List<BomLineResponse> lines) {
        Map<UUID, BomLineResponse> map = new LinkedHashMap<>();
        lines.forEach(l -> map.put(l.componentItemId(), l));
        return map;
    }

    private static boolean sameContent(BomLineResponse a, BomLineResponse b) {
        return a.qtyPerBase().compareTo(b.qtyPerBase()) == 0 && a.uom().equals(b.uom()) && a.scrapPct().compareTo(b.scrapPct()) == 0
                && a.issueMethod().equals(b.issueMethod()) && a.optional() == b.optional() && java.util.Objects.equals(a.note(), b.note());
    }

    private static BigDecimal yieldOf(BomVersionRequest req) {
        return req.yieldPct() == null ? BigDecimal.valueOf(100) : req.yieldPct();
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
