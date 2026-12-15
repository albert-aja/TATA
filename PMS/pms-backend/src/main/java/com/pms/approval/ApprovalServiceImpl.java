package com.pms.approval;

import com.pms.approval.ApprovalDtos.ApprovalDecisionResponse;
import com.pms.approval.ApprovalDtos.ApprovalHistoryResponse;
import com.pms.approval.ApprovalDtos.ApprovalRequestResponse;
import com.pms.approval.ApprovalDtos.ApprovalRequestSummary;
import com.pms.approval.ApprovalDtos.ApprovalStepResponse;
import com.pms.approval.ApprovalStore.DecisionLookup;
import com.pms.approval.ApprovalStore.DecisionRecord;
import com.pms.approval.ApprovalStore.HistoryRecord;
import com.pms.approval.ApprovalStore.PolicyRecord;
import com.pms.approval.ApprovalStore.PolicyStepApproverRecord;
import com.pms.approval.ApprovalStore.PolicyStepRecord;
import com.pms.approval.ApprovalStore.RequestRecord;
import com.pms.approval.ApprovalStore.RequestStepRecord;
import com.pms.platform.audit.AuditService;
import com.pms.platform.audit.AuditablePrincipal;
import com.pms.platform.events.ApprovalRequestedEvent;
import com.pms.platform.scope.FactoryDirectory;
import com.pms.platform.scope.ScopeContext;
import com.pms.platform.scope.ScopeGuard;
import com.pms.platform.web.BusinessRuleException;
import com.pms.platform.web.ConflictException;
import com.pms.platform.web.NotFoundException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
class ApprovalServiceImpl implements ApprovalService {

    private final ApprovalStore store;
    private final ScopeGuard scope;
    private final FactoryDirectory factories;
    private final AuditService audit;
    private final ApplicationEventPublisher events;
    private final Clock clock;
    private final ObjectProvider<ApprovalOutcomeHandler> handlers;

    ApprovalServiceImpl(ApprovalStore store,
                        ScopeGuard scope,
                        FactoryDirectory factories,
                        AuditService audit,
                        ApplicationEventPublisher events,
                        Clock clock,
                        ObjectProvider<ApprovalOutcomeHandler> handlers) {
        this.store = store;
        this.scope = scope;
        this.factories = factories;
        this.audit = audit;
        this.events = events;
        this.clock = clock;
        this.handlers = handlers;
    }

    @Override
    public ApprovalRequestResponse submit(ApprovalSubmitCommand command) {
        Objects.requireNonNull(command, "command");
        String docType = normDocType(command.docType());
        Instant now = Instant.now(clock);
        UUID actor = command.requestedBy() != null ? command.requestedBy() : currentStaff();

        if (command.commandId() != null) {
            Optional<RequestRecord> existing = store.findRequestByCommandId(command.commandId());
            if (existing.isPresent()) {
                RequestRecord e = existing.get();
                if (!e.docType().equals(docType) || !e.docId().equals(command.docId())) {
                    throw new ConflictException("IDEMPOTENCY_KEY_REUSED",
                            "This Idempotency-Key was already used for another approval submission");
                }
                return toResponse(e);
            }
        }

        List<RequestRecord> priorRequests = store.findByDocumentForUpdate(docType, command.docId());
        boolean resubmission = false;
        for (RequestRecord prev : priorRequests) {
            if ("PENDING".equals(prev.status())) {
                throw new ConflictException("An approval request is already pending for this document");
            }
            if ("REJECTED".equals(prev.status()) || "CANCELLED".equals(prev.status())) {
                resubmission = true;
                store.updateRequestState(prev.id(), "SUPERSEDED", prev.currentStepNo(), prev.resolutionNote(), prev.resolvedAt());
                store.appendHistory(new HistoryRecord(UUID.randomUUID(), prev.id(), now, actor, "SUPERSEDED",
                        "Superseded by resubmission", Map.of("status", prev.status()), Map.of("status", "SUPERSEDED")));
            }
        }

        PolicyRecord policy = resolvePolicy(docType, command.factoryId(), command.warehouseId(), now);
        if (policy.steps() == null || policy.steps().isEmpty()) {
            throw new BusinessRuleException("APPROVAL_POLICY_INVALID",
                    "Approval policy '" + policy.name() + "' has no steps configured");
        }

        UUID requestId = UUID.randomUUID();
        List<PolicyStepRecord> orderedPolicySteps = policy.steps().stream()
                .sorted(Comparator.comparingInt(PolicyStepRecord::stepNo))
                .toList();

        List<RequestStepRecord> plannedSteps = new ArrayList<>();
        RequestStepRecord firstActive = null;
        for (PolicyStepRecord ps : orderedPolicySteps) {
            boolean applies = ApprovalConditionEvaluator.matches(ps.condition(), command.metrics());
            String stepStatus;
            Instant activatedAt = null;
            Instant completedAt = null;
            if (!applies) {
                stepStatus = "SKIPPED";
                completedAt = now;
            } else if (firstActive == null) {
                stepStatus = "ACTIVE";
                activatedAt = now;
            } else {
                stepStatus = "WAITING";
            }
            RequestStepRecord stepRec = new RequestStepRecord(
                    UUID.randomUUID(), requestId, ps.id(), ps.stepNo(), ps.name(),
                    ps.mode(), ps.approverPermission(), ps.approverScopeRule(), ps.minApprovals(),
                    stepStatus, activatedAt, completedAt);
            plannedSteps.add(stepRec);
            if ("ACTIVE".equals(stepStatus)) {
                firstActive = stepRec;
            }
        }

        String initialStatus = firstActive == null ? "APPROVED" : "PENDING";
        int initialStepNo = firstActive == null
                ? orderedPolicySteps.get(orderedPolicySteps.size() - 1).stepNo()
                : firstActive.stepNo();
        Instant resolvedAt = firstActive == null ? now : null;
        String resolutionNote = firstActive == null ? "Auto-approved: all conditional steps skipped" : null;

        RequestRecord saved = store.insertRequest(new RequestRecord(
                requestId, policy.id(), policy.version(), docType, command.docId(), command.docNo(),
                command.factoryId(), command.warehouseId(), actor, now, initialStatus, initialStepNo,
                command.metrics(), resolutionNote, resolvedAt, command.commandId()));
        store.insertRequestSteps(plannedSteps);

        store.appendHistory(new HistoryRecord(
                UUID.randomUUID(), requestId, now, actor,
                resubmission ? "RESUBMITTED" : "SUBMITTED",
                null, null, Map.of("policyVersion", policy.version(), "status", initialStatus)));

        if (firstActive != null) {
            store.appendHistory(new HistoryRecord(
                    UUID.randomUUID(), requestId, now, actor, "STEP_ACTIVATED",
                    "Step " + firstActive.stepNo() + ": " + firstActive.name(),
                    null, Map.of("stepNo", firstActive.stepNo(), "status", "ACTIVE")));
            publishStepRequested(saved, firstActive);
        } else {
            store.appendHistory(new HistoryRecord(
                    UUID.randomUUID(), requestId, now, actor, "APPROVED",
                    resolutionNote, null, Map.of("status", "APPROVED")));
            invokeHandlerApproved(docType, command.docId(), actor, resolutionNote, command.commandId());
        }

        audit.record("APPROVAL_REQUEST_SUBMITTED", "approval_request", requestId, command.factoryId(), null,
                Map.of("docType", docType, "docId", command.docId(), "status", initialStatus));
        return toResponse(saved);
    }

    @Override
    public ApprovalRequestResponse approve(UUID requestId, String note, String via, UUID commandId) {
        return decide(requestId, "APPROVE", note, via, commandId);
    }

    @Override
    public ApprovalRequestResponse reject(UUID requestId, String reason, String via, UUID commandId) {
        if (reason == null || reason.isBlank()) {
            throw new BusinessRuleException("REJECTION_REASON_REQUIRED", "A rejection reason is required");
        }
        return decide(requestId, "REJECT", reason.trim(), via, commandId);
    }

    @Override
    public ApprovalRequestResponse approveByDocument(String docType, UUID docId, String note, String via, UUID commandId) {
        RequestRecord req = findPendingOrReplayByCommand(normDocType(docType), docId, commandId);
        return decide(req.id(), "APPROVE", note, via, commandId);
    }

    @Override
    public ApprovalRequestResponse rejectByDocument(String docType, UUID docId, String reason, String via, UUID commandId) {
        if (reason == null || reason.isBlank()) {
            throw new BusinessRuleException("REJECTION_REASON_REQUIRED", "A rejection reason is required");
        }
        RequestRecord req = findPendingOrReplayByCommand(normDocType(docType), docId, commandId);
        return decide(req.id(), "REJECT", reason.trim(), via, commandId);
    }

    @Override
    public void cancelByDocumentIfPending(String docType, UUID docId, String note) {
        Optional<RequestRecord> pending = store.findPendingByDocumentForUpdate(normDocType(docType), docId);
        if (pending.isPresent()) {
            cancel(pending.get().id(), note);
        }
    }

    @Override
    public ApprovalRequestResponse cancel(UUID requestId, String note) {
        UUID actor = currentStaff();
        RequestRecord req = store.lockRequest(requestId)
                .orElseThrow(() -> new NotFoundException("Approval request not found"));
        requireRequestVisible(req);
        if (!"PENDING".equals(req.status())) {
            throw new ConflictException("Only a pending approval request can be cancelled (current status: " + req.status() + ")");
        }
        boolean isRequester = actor.equals(req.requestedBy());
        boolean isAdmin = scope.orgWide("APPROVAL_POLICY_MANAGE");
        if (!isRequester && !isAdmin) {
            throw new AccessDeniedException("Only the requester or an approval policy administrator can cancel this request");
        }
        Instant now = Instant.now(clock);
        String trimmed = blankToNull(note);
        store.updateRequestState(requestId, "CANCELLED", req.currentStepNo(), trimmed, now);
        store.appendHistory(new HistoryRecord(
                UUID.randomUUID(), requestId, now, actor, "CANCELLED",
                trimmed, Map.of("status", "PENDING"), Map.of("status", "CANCELLED")));

        invokeHandlerCancelled(req.docType(), req.docId(), actor);
        audit.record("APPROVAL_REQUEST_CANCELLED", "approval_request", requestId, req.factoryId(), null,
                Map.of("docType", req.docType(), "docId", req.docId(), "actorId", actor));
        return toResponse(store.findRequest(requestId).orElseThrow());
    }

    @Override
    @Transactional(readOnly = true)
    public List<ApprovalRequestSummary> inbox(String docType, UUID factoryId, int limit) {
        UUID me = currentStaff();
        ScopeContext ctx = scope.current();
        List<RequestRecord> candidates = store.findPendingRequests(docType, factoryId, Math.max(limit, 200));
        List<ApprovalRequestSummary> out = new ArrayList<>();
        for (RequestRecord req : candidates) {
            if (out.size() >= Math.max(1, Math.min(limit, 500))) {
                break;
            }
            PolicyRecord policy = store.findPolicy(req.policyId()).orElse(null);
            if (policy == null) {
                continue;
            }
            List<RequestStepRecord> steps = store.findSteps(req.id());
            RequestStepRecord active = steps.stream()
                    .filter(s -> "ACTIVE".equals(s.status()))
                    .findFirst()
                    .orElse(null);
            if (active == null) {
                continue;
            }
            List<DecisionRecord> decisions = store.findDecisionsByRequest(req.id());
            if (!isEligibleToDecide(me, ctx, req, policy, active, decisions, false)) {
                continue;
            }
            int approvals = (int) decisions.stream()
                    .filter(d -> d.requestStepId().equals(active.id()) && "APPROVE".equals(d.decision()))
                    .count();
            out.add(toSummary(req, active, approvals));
        }
        return out;
    }

    @Override
    @Transactional(readOnly = true)
    public List<ApprovalRequestSummary> list(String docType, UUID docId, String status, int limit) {
        ScopeContext ctx = scope.current();
        List<RequestRecord> rows = store.findRequests(docType, docId, status, Math.max(limit, 200));
        List<ApprovalRequestSummary> out = new ArrayList<>();
        for (RequestRecord req : rows) {
            if (!isVisible(ctx, req)) {
                continue;
            }
            List<RequestStepRecord> steps = store.findSteps(req.id());
            RequestStepRecord active = steps.stream()
                    .filter(s -> s.stepNo() == req.currentStepNo())
                    .findFirst()
                    .orElse(null);
            int approvals = 0;
            if (active != null) {
                List<DecisionRecord> decisions = store.findDecisionsByRequest(req.id());
                UUID activeId = active.id();
                approvals = (int) decisions.stream()
                        .filter(d -> d.requestStepId().equals(activeId) && "APPROVE".equals(d.decision()))
                        .count();
            }
            out.add(toSummary(req, active, approvals));
            if (out.size() >= Math.max(1, Math.min(limit, 500))) {
                break;
            }
        }
        return out;
    }

    @Override
    @Transactional(readOnly = true)
    public ApprovalRequestResponse get(UUID requestId) {
        RequestRecord req = store.findRequest(requestId)
                .orElseThrow(() -> new NotFoundException("Approval request not found"));
        requireRequestVisible(req);
        return toResponse(req);
    }

    // ------------------------------------------------------------ decision execution
    private ApprovalRequestResponse decide(UUID requestId, String decisionType, String note, String via, UUID commandId) {
        UUID actor = currentStaff();
        String normVia = normalizeVia(via);
        if (commandId != null) {
            Optional<DecisionLookup> existing = store.findDecisionByCommandId(commandId);
            if (existing.isPresent()) {
                DecisionLookup dl = existing.get();
                if (!dl.requestId().equals(requestId) || !dl.decidedBy().equals(actor) || !dl.decision().equals(decisionType)) {
                    throw new ConflictException("IDEMPOTENCY_KEY_REUSED",
                            "This Idempotency-Key was already used for another approval decision");
                }
                return toResponse(store.findRequest(requestId).orElseThrow());
            }
        }

        RequestRecord req = store.lockRequest(requestId)
                .orElseThrow(() -> new NotFoundException("Approval request not found"));
        if (!"PENDING".equals(req.status())) {
            throw new ConflictException("Approval request is not pending (current status: " + req.status() + ")");
        }

        PolicyRecord policy = store.findPolicy(req.policyId())
                .orElseThrow(() -> new IllegalStateException("Missing approval policy " + req.policyId()));
        List<RequestStepRecord> steps = store.findSteps(requestId);
        RequestStepRecord active = steps.stream()
                .filter(s -> "ACTIVE".equals(s.status()))
                .findFirst()
                .orElseThrow(() -> new ConflictException("Approval request has no active step"));

        List<DecisionRecord> decisions = store.findDecisionsByRequest(requestId);
        isEligibleToDecide(actor, scope.current(), req, policy, active, decisions, true);

        Instant now = Instant.now(clock);
        String cleanNote = blankToNull(note);
        store.insertDecision(new DecisionRecord(
                UUID.randomUUID(), active.id(), actor, decisionType, cleanNote, now, normVia, commandId));

        if ("REJECT".equals(decisionType)) {
            store.updateRequestStepState(active.id(), "REJECTED", active.activatedAt(), now);
            store.updateRequestState(requestId, "REJECTED", active.stepNo(), cleanNote, now);
            store.appendHistory(new HistoryRecord(
                    UUID.randomUUID(), requestId, now, actor, "REJECTED",
                    cleanNote, Map.of("stepNo", active.stepNo(), "status", "PENDING"),
                    Map.of("stepNo", active.stepNo(), "status", "REJECTED")));
            invokeHandlerRejected(req.docType(), req.docId(), actor, cleanNote);
            audit.record("APPROVAL_REQUEST_REJECTED", "approval_request", requestId, req.factoryId(), null,
                    Map.of("docType", req.docType(), "docId", req.docId(), "stepNo", active.stepNo(), "via", normVia));
            return toResponse(store.findRequest(requestId).orElseThrow());
        }

        // APPROVE path
        store.appendHistory(new HistoryRecord(
                UUID.randomUUID(), requestId, now, actor, "APPROVED",
                cleanNote, Map.of("stepNo", active.stepNo()),
                Map.of("stepNo", active.stepNo(), "decidedBy", actor.toString())));

        long approvalsOnStep = decisions.stream()
                .filter(d -> d.requestStepId().equals(active.id()) && "APPROVE".equals(d.decision()))
                .count() + 1;

        int requiredApprovals = requiredApprovalsForStep(active);
        if (approvalsOnStep >= requiredApprovals) {
            store.updateRequestStepState(active.id(), "APPROVED", active.activatedAt(), now);
            RequestStepRecord nextWaiting = steps.stream()
                    .filter(s -> "WAITING".equals(s.status()) && s.stepNo() > active.stepNo())
                    .min(Comparator.comparingInt(RequestStepRecord::stepNo))
                    .orElse(null);
            if (nextWaiting != null) {
                store.updateRequestStepState(nextWaiting.id(), "ACTIVE", now, null);
                store.updateRequestState(requestId, "PENDING", nextWaiting.stepNo(), null, null);
                store.appendHistory(new HistoryRecord(
                        UUID.randomUUID(), requestId, now, actor, "STEP_ACTIVATED",
                        "Step " + nextWaiting.stepNo() + ": " + nextWaiting.name(),
                        Map.of("stepNo", active.stepNo()), Map.of("stepNo", nextWaiting.stepNo(), "status", "ACTIVE")));
                publishStepRequested(req, nextWaiting);
            } else {
                store.updateRequestState(requestId, "APPROVED", active.stepNo(), cleanNote, now);
                invokeHandlerApproved(req.docType(), req.docId(), actor, cleanNote, commandId);
                audit.record("APPROVAL_REQUEST_APPROVED", "approval_request", requestId, req.factoryId(), null,
                        Map.of("docType", req.docType(), "docId", req.docId(), "via", normVia));
            }
        }

        return toResponse(store.findRequest(requestId).orElseThrow());
    }

    private RequestRecord findPendingOrReplayByCommand(String docType, UUID docId, UUID commandId) {
        if (commandId != null) {
            Optional<DecisionLookup> existing = store.findDecisionByCommandId(commandId);
            if (existing.isPresent()) {
                RequestRecord req = store.findRequest(existing.get().requestId())
                        .orElseThrow(() -> new NotFoundException("Approval request not found"));
                if (!req.docType().equals(docType) || !req.docId().equals(docId)) {
                    throw new ConflictException("IDEMPOTENCY_KEY_REUSED",
                            "This Idempotency-Key was already used for another document");
                }
                return req;
            }
        }
        return store.findPendingByDocumentForUpdate(docType, docId)
                .orElseThrow(() -> new ConflictException("No pending approval request exists for this document"));
    }

    // ------------------------------------------------------------ eligibility & policy resolution
    private boolean isEligibleToDecide(UUID actor,
                                       ScopeContext ctx,
                                       RequestRecord req,
                                       PolicyRecord policy,
                                       RequestStepRecord active,
                                       List<DecisionRecord> existingDecisions,
                                       boolean throwOnFail) {
        if (actor.equals(req.requestedBy())) {
            if (throwOnFail) {
                throw new AccessDeniedException("The person who submitted this document cannot approve or reject it");
            }
            return false;
        }

        boolean alreadyDecidedThisStep = existingDecisions.stream()
                .anyMatch(d -> d.requestStepId().equals(active.id()) && d.decidedBy().equals(actor));
        if (alreadyDecidedThisStep) {
            if (throwOnFail) {
                throw new ConflictException("You have already recorded a decision on this approval step");
            }
            return false;
        }

        if (!policy.allowSameApprover()) {
            boolean approvedPriorStep = existingDecisions.stream()
                    .anyMatch(d -> !d.requestStepId().equals(active.id())
                            && "APPROVE".equals(d.decision())
                            && d.decidedBy().equals(actor));
            if (approvedPriorStep) {
                if (throwOnFail) {
                    throw new AccessDeniedException("The same person cannot approve multiple steps under this policy");
                }
                return false;
            }
        }

        String perm = active.approverPermission();
        switch (active.approverScopeRule()) {
            case "ORG" -> {
                if (perm == null || perm.isBlank() || !ctx.isOrgWide(perm)) {
                    if (throwOnFail) {
                        throw new AccessDeniedException("Missing organization-wide permission " + perm);
                    }
                    return false;
                }
            }
            case "DOCUMENT_LOCATION" -> {
                if (perm == null || perm.isBlank()) {
                    if (throwOnFail) {
                        throw new AccessDeniedException("Missing approver permission configuration");
                    }
                    return false;
                }
                boolean permitted;
                if (req.warehouseId() != null && req.factoryId() != null) {
                    permitted = ctx.canWarehouse(perm, req.factoryId(), req.warehouseId());
                } else if (req.factoryId() != null) {
                    permitted = ctx.can(perm, req.factoryId());
                } else {
                    permitted = ctx.isOrgWide(perm);
                }
                if (!permitted) {
                    if (throwOnFail) {
                        throw new AccessDeniedException("Missing " + perm + " for this document's scope");
                    }
                    return false;
                }
            }
            case "NAMED" -> {
                List<PolicyStepApproverRecord> approvers = active.policyStepId() == null
                        ? List.of()
                        : store.findStepApprovers(active.policyStepId());
                boolean named = approvers.stream().anyMatch(a -> actor.equals(a.staffProfileId()));
                boolean permOk = perm == null || perm.isBlank() || hasPermissionInDocScope(ctx, perm, req);
                if (!named || !permOk) {
                    if (throwOnFail) {
                        throw new AccessDeniedException("You are not a designated approver for this step");
                    }
                    return false;
                }
            }
            default -> {
                if (throwOnFail) {
                    throw new AccessDeniedException("Unsupported approver scope rule: " + active.approverScopeRule());
                }
                return false;
            }
        }
        return true;
    }

    private int requiredApprovalsForStep(RequestStepRecord step) {
        if ("PARALLEL_ALL".equals(step.mode()) && "NAMED".equals(step.approverScopeRule()) && step.policyStepId() != null) {
            int namedCount = (int) store.findStepApprovers(step.policyStepId()).stream()
                    .map(PolicyStepApproverRecord::staffProfileId)
                    .filter(Objects::nonNull)
                    .distinct()
                    .count();
            return Math.max(step.minApprovals(), namedCount);
        }
        return Math.max(1, step.minApprovals());
    }

    private PolicyRecord resolvePolicy(String docType, UUID factoryId, UUID warehouseId, Instant at) {
        List<PolicyRecord> active = store.findActivePoliciesForDocType(docType, at);
        if (active.isEmpty()) {
            throw new BusinessRuleException("NO_APPROVAL_POLICY", "No active approval policy configured for " + docType);
        }
        if (warehouseId != null) {
            Optional<PolicyRecord> wh = active.stream()
                    .filter(p -> "WAREHOUSE".equals(p.scopeType()) && warehouseId.equals(p.scopeId()))
                    .findFirst();
            if (wh.isPresent()) {
                return wh.get();
            }
        }
        if (factoryId != null) {
            Optional<PolicyRecord> fac = active.stream()
                    .filter(p -> "FACTORY".equals(p.scopeType()) && factoryId.equals(p.scopeId()))
                    .findFirst();
            if (fac.isPresent()) {
                return fac.get();
            }
            UUID legalEntityId = factories.find(factoryId).map(FactoryDirectory.FactoryRef::legalEntityId).orElse(null);
            if (legalEntityId != null) {
                Optional<PolicyRecord> le = active.stream()
                        .filter(p -> "LEGAL_ENTITY".equals(p.scopeType()) && legalEntityId.equals(p.scopeId()))
                        .findFirst();
                if (le.isPresent()) {
                    return le.get();
                }
            }
        }
        return active.stream()
                .filter(p -> "ORG".equals(p.scopeType()))
                .findFirst()
                .orElseThrow(() -> new BusinessRuleException("NO_APPROVAL_POLICY",
                        "No active approval policy matches scope for " + docType));
    }

    // ------------------------------------------------------------ handlers & events
    private void invokeHandlerApproved(String docType, UUID docId, UUID decidedBy, String note, UUID commandId) {
        findHandler(docType).onApproved(docId, decidedBy, note, commandId);
    }

    private void invokeHandlerRejected(String docType, UUID docId, UUID decidedBy, String reason) {
        findHandler(docType).onRejected(docId, decidedBy, reason);
    }

    private void invokeHandlerCancelled(String docType, UUID docId, UUID actorId) {
        handlers.stream().filter(h -> h.supports(docType)).findFirst()
                .ifPresent(h -> h.onCancelled(docId, actorId));
    }

    private ApprovalOutcomeHandler findHandler(String docType) {
        return handlers.stream()
                .filter(h -> h.supports(docType))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("No ApprovalOutcomeHandler registered for docType " + docType));
    }

    private void publishStepRequested(RequestRecord req, RequestStepRecord step) {
        String perm = step.approverPermission();
        if (perm == null || perm.isBlank()) {
            return;
        }
        UUID eventFactoryId = "ORG".equals(step.approverScopeRule()) ? null : req.factoryId();
        events.publishEvent(new ApprovalRequestedEvent(
                req.docType(), req.docId(), req.docNo(), eventFactoryId, perm, req.requestedBy()));
    }

    // ------------------------------------------------------------ visibility & mapping
    private void requireRequestVisible(RequestRecord req) {
        if (!isVisible(scope.current(), req)) {
            throw new NotFoundException("Approval request not found");
        }
    }

    private boolean isVisible(ScopeContext ctx, RequestRecord req) {
        if (ctx.isOrgWide("APPROVAL_VIEW") || ctx.isOrgWide("APPROVAL_POLICY_MANAGE")) {
            return true;
        }
        UUID me = JdbcApprovalStore.currentStaffOrNull();
        if (me != null && me.equals(req.requestedBy())) {
            return true;
        }
        if (req.factoryId() != null && req.warehouseId() != null) {
            return ctx.canWarehouse("APPROVAL_VIEW", req.factoryId(), req.warehouseId());
        }
        if (req.factoryId() != null) {
            return ctx.can("APPROVAL_VIEW", req.factoryId());
        }
        return ctx.permissions().contains("APPROVAL_VIEW");
    }

    private static boolean hasPermissionInDocScope(ScopeContext ctx, String perm, RequestRecord req) {
        if (req.warehouseId() != null && req.factoryId() != null) {
            return ctx.canWarehouse(perm, req.factoryId(), req.warehouseId());
        }
        if (req.factoryId() != null) {
            return ctx.can(perm, req.factoryId());
        }
        return ctx.isOrgWide(perm);
    }

    private ApprovalRequestSummary toSummary(RequestRecord r, RequestStepRecord active, int approvalsSoFar) {
        return new ApprovalRequestSummary(
                r.id(), r.policyId(), r.policyVersion(), r.docType(), r.docId(), r.docNo(),
                r.factoryId(), r.warehouseId(), r.requestedBy(), r.requestedAt(),
                r.status(), r.currentStepNo(),
                active == null ? null : active.name(),
                active == null ? null : active.mode(),
                approvalsSoFar,
                active == null ? 0 : requiredApprovalsForStep(active),
                r.metrics(), r.resolutionNote(), r.resolvedAt());
    }

    private ApprovalRequestResponse toResponse(RequestRecord r) {
        List<RequestStepRecord> steps = store.findSteps(r.id());
        List<DecisionRecord> decisions = store.findDecisionsByRequest(r.id());
        Map<UUID, List<ApprovalDecisionResponse>> byStep = new LinkedHashMap<>();
        for (DecisionRecord d : decisions) {
            byStep.computeIfAbsent(d.requestStepId(), k -> new ArrayList<>())
                    .add(new ApprovalDecisionResponse(d.id(), d.decidedBy(), d.decision(), d.reason(), d.decidedAt(), d.via()));
        }
        List<ApprovalStepResponse> stepDtos = steps.stream()
                .map(s -> new ApprovalStepResponse(
                        s.id(), s.stepNo(), s.name(), s.mode(), s.approverPermission(), s.approverScopeRule(),
                        requiredApprovalsForStep(s), s.status(), s.activatedAt(), s.completedAt(),
                        byStep.getOrDefault(s.id(), List.of())))
                .toList();
        List<ApprovalHistoryResponse> historyDtos = store.findHistory(r.id()).stream()
                .map(h -> new ApprovalHistoryResponse(h.id(), h.at(), h.actorId(), h.event(), h.note(), h.before(), h.after()))
                .toList();
        return new ApprovalRequestResponse(
                r.id(), r.policyId(), r.policyVersion(), r.docType(), r.docId(), r.docNo(),
                r.factoryId(), r.warehouseId(), r.requestedBy(), r.requestedAt(), r.status(),
                r.currentStepNo(), r.metrics(), r.resolutionNote(), r.resolvedAt(), stepDtos, historyDtos);
    }

    private static String normDocType(String docType) {
        if (docType == null || docType.isBlank()) {
            throw new BusinessRuleException("docType is required");
        }
        return docType.trim().toUpperCase(Locale.ROOT);
    }

    private static String normalizeVia(String via) {
        if (via == null || via.isBlank()) {
            return "WEB";
        }
        String u = via.trim().toUpperCase(Locale.ROOT);
        if (!"WEB".equals(u) && !"MOBILE".equals(u)) {
            throw new BusinessRuleException("via must be WEB or MOBILE");
        }
        return u;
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
}
