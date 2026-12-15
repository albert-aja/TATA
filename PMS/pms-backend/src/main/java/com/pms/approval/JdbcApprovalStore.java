package com.pms.approval;

import com.pms.platform.audit.AuditablePrincipal;
import com.pms.platform.idempotency.Idempotency;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

@Repository
class JdbcApprovalStore implements ApprovalStore {

    private final JdbcTemplate jdbc;
    private final JsonMapper json;

    JdbcApprovalStore(JdbcTemplate jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    // ------------------------------------------------------------ policies
    @Override
    public List<PolicyRecord> listPolicies(String docType, String status) {
        String normDoc = blankToNull(docType);
        String normStatus = blankToNull(status);
        List<PolicyRecord> headers = jdbc.query("""
                select id, doc_type, name, version, status, scope_type, scope_id,
                       allow_same_approver, valid_from, valid_to, created_at, updated_at
                  from approval.policy
                 where (? is null or doc_type = ?)
                   and (? is null or status = ?)
                 order by doc_type, scope_type, version desc""",
                this::mapPolicyHeader,
                normDoc, normDoc == null ? null : normDoc.toUpperCase(Locale.ROOT),
                normStatus, normStatus == null ? null : normStatus.toUpperCase(Locale.ROOT));
        return headers.stream().map(this::withSteps).toList();
    }

    @Override
    public Optional<PolicyRecord> findPolicy(UUID id) {
        List<PolicyRecord> rows = jdbc.query("""
                select id, doc_type, name, version, status, scope_type, scope_id,
                       allow_same_approver, valid_from, valid_to, created_at, updated_at
                  from approval.policy
                 where id = ?""", this::mapPolicyHeader, id);
        return rows.isEmpty() ? Optional.empty() : Optional.of(withSteps(rows.get(0)));
    }

    @Override
    public Optional<PolicyRecord> lockPolicy(UUID id) {
        List<PolicyRecord> rows = jdbc.query("""
                select id, doc_type, name, version, status, scope_type, scope_id,
                       allow_same_approver, valid_from, valid_to, created_at, updated_at
                  from approval.policy
                 where id = ?
                 for update""", this::mapPolicyHeader, id);
        return rows.isEmpty() ? Optional.empty() : Optional.of(withSteps(rows.get(0)));
    }

    @Override
    public List<PolicyRecord> findActivePoliciesForDocType(String docType, Instant at) {
        List<PolicyRecord> headers = jdbc.query("""
                select id, doc_type, name, version, status, scope_type, scope_id,
                       allow_same_approver, valid_from, valid_to, created_at, updated_at
                  from approval.policy
                 where doc_type = ?
                   and status = 'ACTIVE'
                   and (valid_from is null or valid_from <= ?)
                   and (valid_to is null or valid_to > ?)
                 order by version desc""",
                this::mapPolicyHeader, docType, Timestamp.from(at), Timestamp.from(at));
        return headers.stream().map(this::withSteps).toList();
    }

    @Override
    public PolicyRecord insertPolicy(PolicyRecord policy, UUID actorId) {
        UUID id = policy.id() == null ? UUID.randomUUID() : policy.id();
        jdbc.update("""
                insert into approval.policy(
                    id, doc_type, name, version, status, scope_type, scope_id,
                    allow_same_approver, valid_from, valid_to, created_by, updated_by)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                id, policy.docType(), policy.name(), policy.version(), policy.status(),
                policy.scopeType(), policy.scopeId(), policy.allowSameApprover(),
                ts(policy.validFrom()), ts(policy.validTo()), actorId, actorId);
        insertPolicySteps(id, policy.steps());
        return findPolicy(id).orElseThrow();
    }

    @Override
    public PolicyRecord updatePolicyDraft(PolicyRecord policy, UUID actorId) {
        jdbc.update("""
                update approval.policy
                   set name = ?, version = ?, scope_type = ?, scope_id = ?,
                       allow_same_approver = ?, valid_from = ?, valid_to = ?,
                       updated_by = ?, updated_at = now()
                 where id = ?""",
                policy.name(), policy.version(), policy.scopeType(), policy.scopeId(),
                policy.allowSameApprover(), ts(policy.validFrom()), ts(policy.validTo()),
                actorId, policy.id());
        jdbc.update("delete from approval.policy_step where policy_id = ?", policy.id());
        insertPolicySteps(policy.id(), policy.steps());
        return findPolicy(policy.id()).orElseThrow();
    }

    @Override
    public void updatePolicyStatus(UUID id, String status, UUID actorId, Instant now) {
        jdbc.update("""
                update approval.policy
                   set status = ?, updated_by = ?, updated_at = ?
                 where id = ?""",
                status, actorId, Timestamp.from(now), id);
    }

    private void insertPolicySteps(UUID policyId, List<PolicyStepRecord> steps) {
        for (PolicyStepRecord s : steps) {
            UUID stepId = s.id() == null ? UUID.randomUUID() : s.id();
            jdbc.update("""
                    insert into approval.policy_step(
                        id, policy_id, step_no, name, mode, approver_permission,
                        approver_scope_rule, min_approvals, condition)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb)""",
                    stepId, policyId, s.stepNo(), s.name(), s.mode(), s.approverPermission(),
                    s.approverScopeRule(), s.minApprovals(),
                    s.condition() == null || s.condition().isEmpty() ? null : json.writeValueAsString(s.condition()));
            if (s.approvers() != null) {
                for (PolicyStepApproverRecord a : s.approvers()) {
                    jdbc.update("""
                            insert into approval.policy_step_approver(id, step_id, staff_profile_id, role_id)
                            values (?, ?, ?, ?)""",
                            a.id() == null ? UUID.randomUUID() : a.id(), stepId, a.staffProfileId(), a.roleId());
                }
            }
        }
    }

    private PolicyRecord withSteps(PolicyRecord header) {
        List<PolicyStepRecord> steps = jdbc.query("""
                select id, policy_id, step_no, name, mode, approver_permission,
                       approver_scope_rule, min_approvals, condition::text as condition_json
                  from approval.policy_step
                 where policy_id = ?
                 order by step_no""",
                (rs, n) -> {
                    UUID stepId = rs.getObject("id", UUID.class);
                    return new PolicyStepRecord(
                            stepId,
                            rs.getObject("policy_id", UUID.class),
                            rs.getInt("step_no"),
                            rs.getString("name"),
                            rs.getString("mode"),
                            rs.getString("approver_permission"),
                            rs.getString("approver_scope_rule"),
                            rs.getInt("min_approvals"),
                            readMap(rs.getString("condition_json")),
                            findStepApprovers(stepId));
                }, header.id());
        return new PolicyRecord(header.id(), header.docType(), header.name(), header.version(), header.status(),
                header.scopeType(), header.scopeId(), header.allowSameApprover(),
                header.validFrom(), header.validTo(), header.createdAt(), header.updatedAt(), steps);
    }

    @Override
    public List<PolicyStepApproverRecord> findStepApprovers(UUID policyStepId) {
        return jdbc.query("""
                select id, step_id, staff_profile_id, role_id
                  from approval.policy_step_approver
                 where step_id = ?""",
                (rs, n) -> new PolicyStepApproverRecord(
                        rs.getObject("id", UUID.class),
                        rs.getObject("step_id", UUID.class),
                        rs.getObject("staff_profile_id", UUID.class),
                        rs.getObject("role_id", UUID.class)),
                policyStepId);
    }

    // ------------------------------------------------------------ requests & steps
    @Override
    public Optional<RequestRecord> findRequest(UUID id) {
        List<RequestRecord> rows = jdbc.query("""
                select id, policy_id, policy_version, doc_type, doc_id, doc_no, factory_id, warehouse_id,
                       requested_by, requested_at, status, current_step_no, metrics::text as metrics_json,
                       resolution_note, resolved_at, command_id
                  from approval.request
                 where id = ?""", this::mapRequest, id);
        return rows.stream().findFirst();
    }

    @Override
    public Optional<RequestRecord> lockRequest(UUID id) {
        List<RequestRecord> rows = jdbc.query("""
                select id, policy_id, policy_version, doc_type, doc_id, doc_no, factory_id, warehouse_id,
                       requested_by, requested_at, status, current_step_no, metrics::text as metrics_json,
                       resolution_note, resolved_at, command_id
                  from approval.request
                 where id = ?
                 for update""", this::mapRequest, id);
        return rows.stream().findFirst();
    }

    @Override
    public Optional<RequestRecord> findRequestByCommandId(UUID commandId) {
        if (commandId == null) {
            return Optional.empty();
        }
        Idempotency.lock(jdbc, "approval-submit", commandId);
        List<RequestRecord> rows = jdbc.query("""
                select id, policy_id, policy_version, doc_type, doc_id, doc_no, factory_id, warehouse_id,
                       requested_by, requested_at, status, current_step_no, metrics::text as metrics_json,
                       resolution_note, resolved_at, command_id
                  from approval.request
                 where command_id = ?""", this::mapRequest, commandId);
        return rows.stream().findFirst();
    }

    @Override
    public Optional<RequestRecord> findPendingByDocumentForUpdate(String docType, UUID docId) {
        List<RequestRecord> rows = jdbc.query("""
                select id, policy_id, policy_version, doc_type, doc_id, doc_no, factory_id, warehouse_id,
                       requested_by, requested_at, status, current_step_no, metrics::text as metrics_json,
                       resolution_note, resolved_at, command_id
                  from approval.request
                 where doc_type = ? and doc_id = ? and status = 'PENDING'
                 for update""", this::mapRequest, docType, docId);
        return rows.stream().findFirst();
    }

    @Override
    public List<RequestRecord> findByDocumentForUpdate(String docType, UUID docId) {
        return jdbc.query("""
                select id, policy_id, policy_version, doc_type, doc_id, doc_no, factory_id, warehouse_id,
                       requested_by, requested_at, status, current_step_no, metrics::text as metrics_json,
                       resolution_note, resolved_at, command_id
                  from approval.request
                 where doc_type = ? and doc_id = ?
                 order by requested_at desc
                 for update""", this::mapRequest, docType, docId);
    }

    @Override
    public List<RequestRecord> findRequests(String docType, UUID docId, String status, int limit) {
        String normDocType = blankToNull(docType);
        String normStatus = blankToNull(status);
        int clamped = Math.max(1, Math.min(limit, 500));
        return jdbc.query("""
                select id, policy_id, policy_version, doc_type, doc_id, doc_no, factory_id, warehouse_id,
                       requested_by, requested_at, status, current_step_no, metrics::text as metrics_json,
                       resolution_note, resolved_at, command_id
                  from approval.request
                 where (? is null or doc_type = ?)
                   and (?::uuid is null or doc_id = ?::uuid)
                   and (? is null or status = ?)
                 order by requested_at desc
                 limit ?""",
                this::mapRequest,
                normDocType, normDocType == null ? null : normDocType.toUpperCase(Locale.ROOT),
                docId, docId,
                normStatus, normStatus == null ? null : normStatus.toUpperCase(Locale.ROOT),
                clamped);
    }

    @Override
    public List<RequestRecord> findPendingRequests(String docType, UUID factoryId, int limit) {
        String normDocType = blankToNull(docType);
        int clamped = Math.max(1, Math.min(limit, 500));
        return jdbc.query("""
                select id, policy_id, policy_version, doc_type, doc_id, doc_no, factory_id, warehouse_id,
                       requested_by, requested_at, status, current_step_no, metrics::text as metrics_json,
                       resolution_note, resolved_at, command_id
                  from approval.request
                 where status = 'PENDING'
                   and (? is null or doc_type = ?)
                   and (?::uuid is null or factory_id = ?::uuid)
                 order by requested_at asc
                 limit ?""",
                this::mapRequest,
                normDocType, normDocType == null ? null : normDocType.toUpperCase(Locale.ROOT),
                factoryId, factoryId,
                clamped);
    }

    @Override
    public RequestRecord insertRequest(RequestRecord req) {
        UUID id = req.id() == null ? UUID.randomUUID() : req.id();
        jdbc.update("""
                insert into approval.request(
                    id, policy_id, policy_version, doc_type, doc_id, doc_no, factory_id, warehouse_id,
                    requested_by, requested_at, status, current_step_no, metrics, resolution_note, resolved_at, command_id)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?, ?, ?)""",
                id, req.policyId(), req.policyVersion(), req.docType(), req.docId(), req.docNo(),
                req.factoryId(), req.warehouseId(), req.requestedBy(), ts(req.requestedAt()),
                req.status(), req.currentStepNo(), writeMap(req.metrics()),
                req.resolutionNote(), ts(req.resolvedAt()), req.commandId());
        return findRequest(id).orElseThrow();
    }

    @Override
    public void updateRequestState(UUID requestId, String status, int currentStepNo, String resolutionNote, Instant resolvedAt) {
        jdbc.update("""
                update approval.request
                   set status = ?, current_step_no = ?, resolution_note = ?, resolved_at = ?
                 where id = ?""",
                status, currentStepNo, resolutionNote, ts(resolvedAt), requestId);
    }

    @Override
    public List<RequestStepRecord> findSteps(UUID requestId) {
        return jdbc.query("""
                select id, request_id, policy_step_id, step_no, name, mode, approver_permission,
                       approver_scope_rule, min_approvals, status, activated_at, completed_at
                  from approval.request_step
                 where request_id = ?
                 order by step_no""", this::mapRequestStep, requestId);
    }

    @Override
    public void insertRequestSteps(List<RequestStepRecord> steps) {
        for (RequestStepRecord s : steps) {
            jdbc.update("""
                    insert into approval.request_step(
                        id, request_id, policy_step_id, step_no, name, mode, approver_permission,
                        approver_scope_rule, min_approvals, status, activated_at, completed_at)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                    s.id() == null ? UUID.randomUUID() : s.id(),
                    s.requestId(), s.policyStepId(), s.stepNo(), s.name(), s.mode(),
                    s.approverPermission(), s.approverScopeRule(), s.minApprovals(),
                    s.status(), ts(s.activatedAt()), ts(s.completedAt()));
        }
    }

    @Override
    public void updateRequestStepState(UUID stepId, String status, Instant activatedAt, Instant completedAt) {
        jdbc.update("""
                update approval.request_step
                   set status = ?, activated_at = ?, completed_at = ?
                 where id = ?""",
                status, ts(activatedAt), ts(completedAt), stepId);
    }

    // ------------------------------------------------------------ decisions & history
    @Override
    public Optional<DecisionLookup> findDecisionByCommandId(UUID commandId) {
        if (commandId == null) {
            return Optional.empty();
        }
        Idempotency.lock(jdbc, "approval-decision", commandId);
        List<DecisionLookup> rows = jdbc.query("""
                select d.id as decision_id, s.request_id, d.request_step_id, d.decided_by, d.decision
                  from approval.decision d
                  join approval.request_step s on s.id = d.request_step_id
                 where d.command_id = ?""",
                (rs, n) -> new DecisionLookup(
                        rs.getObject("decision_id", UUID.class),
                        rs.getObject("request_id", UUID.class),
                        rs.getObject("request_step_id", UUID.class),
                        rs.getObject("decided_by", UUID.class),
                        rs.getString("decision")),
                commandId);
        return rows.stream().findFirst();
    }

    @Override
    public List<DecisionRecord> findDecisionsByRequest(UUID requestId) {
        return jdbc.query("""
                select d.id, d.request_step_id, d.decided_by, d.decision, d.reason, d.decided_at, d.via, d.command_id
                  from approval.decision d
                  join approval.request_step s on s.id = d.request_step_id
                 where s.request_id = ?
                 order by d.decided_at asc""",
                (rs, n) -> new DecisionRecord(
                        rs.getObject("id", UUID.class),
                        rs.getObject("request_step_id", UUID.class),
                        rs.getObject("decided_by", UUID.class),
                        rs.getString("decision"),
                        rs.getString("reason"),
                        instant(rs.getTimestamp("decided_at")),
                        rs.getString("via"),
                        rs.getObject("command_id", UUID.class)),
                requestId);
    }

    @Override
    public DecisionRecord insertDecision(DecisionRecord d) {
        UUID id = d.id() == null ? UUID.randomUUID() : d.id();
        jdbc.update("""
                insert into approval.decision(id, request_step_id, decided_by, decision, reason, decided_at, via, command_id)
                values (?, ?, ?, ?, ?, ?, ?, ?)""",
                id, d.requestStepId(), d.decidedBy(), d.decision(), d.reason(),
                ts(d.decidedAt()), d.via(), d.commandId());
        return new DecisionRecord(id, d.requestStepId(), d.decidedBy(), d.decision(), d.reason(), d.decidedAt(), d.via(), d.commandId());
    }

    @Override
    public List<HistoryRecord> findHistory(UUID requestId) {
        return jdbc.query("""
                select id, request_id, at, actor_id, event, note, before::text as before_json, after::text as after_json
                  from approval.history
                 where request_id = ?
                 order by at asc""",
                (rs, n) -> new HistoryRecord(
                        rs.getObject("id", UUID.class),
                        rs.getObject("request_id", UUID.class),
                        instant(rs.getTimestamp("at")),
                        rs.getObject("actor_id", UUID.class),
                        rs.getString("event"),
                        rs.getString("note"),
                        readMap(rs.getString("before_json")),
                        readMap(rs.getString("after_json"))),
                requestId);
    }

    @Override
    public void appendHistory(HistoryRecord h) {
        UUID id = h.id() == null ? UUID.randomUUID() : h.id();
        jdbc.update("""
                insert into approval.history(id, request_id, at, actor_id, event, note, before, after)
                values (?, ?, ?, ?, ?, ?, ?::jsonb, ?::jsonb)""",
                id, h.requestId(), ts(h.at()), h.actorId(), h.event(), h.note(),
                h.before() == null ? null : json.writeValueAsString(h.before()),
                h.after() == null ? null : json.writeValueAsString(h.after()));
    }

    // ------------------------------------------------------------ row mappers & helpers
    private PolicyRecord mapPolicyHeader(ResultSet rs, int n) throws SQLException {
        return new PolicyRecord(
                rs.getObject("id", UUID.class),
                rs.getString("doc_type"),
                rs.getString("name"),
                rs.getInt("version"),
                rs.getString("status"),
                rs.getString("scope_type"),
                rs.getObject("scope_id", UUID.class),
                rs.getBoolean("allow_same_approver"),
                instant(rs.getTimestamp("valid_from")),
                instant(rs.getTimestamp("valid_to")),
                instant(rs.getTimestamp("created_at")),
                instant(rs.getTimestamp("updated_at")),
                List.of());
    }

    private RequestRecord mapRequest(ResultSet rs, int n) throws SQLException {
        Map<String, Object> metrics = readMap(rs.getString("metrics_json"));
        return new RequestRecord(
                rs.getObject("id", UUID.class),
                rs.getObject("policy_id", UUID.class),
                rs.getInt("policy_version"),
                rs.getString("doc_type"),
                rs.getObject("doc_id", UUID.class),
                rs.getString("doc_no"),
                rs.getObject("factory_id", UUID.class),
                rs.getObject("warehouse_id", UUID.class),
                rs.getObject("requested_by", UUID.class),
                instant(rs.getTimestamp("requested_at")),
                rs.getString("status"),
                rs.getInt("current_step_no"),
                metrics == null ? Map.of() : metrics,
                rs.getString("resolution_note"),
                instant(rs.getTimestamp("resolved_at")),
                rs.getObject("command_id", UUID.class));
    }

    private RequestStepRecord mapRequestStep(ResultSet rs, int n) throws SQLException {
        return new RequestStepRecord(
                rs.getObject("id", UUID.class),
                rs.getObject("request_id", UUID.class),
                rs.getObject("policy_step_id", UUID.class),
                rs.getInt("step_no"),
                rs.getString("name"),
                rs.getString("mode"),
                rs.getString("approver_permission"),
                rs.getString("approver_scope_rule"),
                rs.getInt("min_approvals"),
                rs.getString("status"),
                instant(rs.getTimestamp("activated_at")),
                instant(rs.getTimestamp("completed_at")));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> readMap(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return new LinkedHashMap<>(json.readValue(raw, Map.class));
    }

    private String writeMap(Map<String, Object> map) {
        return json.writeValueAsString(map == null ? Map.of() : map);
    }

    private static Timestamp ts(Instant i) {
        return i == null ? null : Timestamp.from(i);
    }

    private static Instant instant(Timestamp t) {
        return t == null ? null : t.toInstant();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    static UUID currentStaffOrNull() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof AuditablePrincipal p) {
            return p.auditId();
        }
        return null;
    }
}
