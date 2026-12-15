package com.pms.approval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import com.pms.approval.ApprovalDtos.ApprovalRequestResponse;
import com.pms.approval.ApprovalDtos.ApprovalRequestSummary;
import com.pms.platform.audit.AuditService;
import com.pms.platform.events.ApprovalRequestedEvent;
import com.pms.platform.identity.PmsPrincipal;
import com.pms.platform.scope.FactoryDirectory;
import com.pms.platform.scope.ScopeCatalog;
import com.pms.platform.scope.ScopeContext;
import com.pms.platform.scope.ScopeGrantView;
import com.pms.platform.scope.ScopeGuard;
import com.pms.platform.web.BusinessRuleException;
import com.pms.platform.web.ConflictException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

class ApprovalEngineUnitTest {

    private static final UUID FAC_A = UUID.randomUUID();
    private static final UUID FAC_B = UUID.randomUUID();
    private static final UUID WH_A1 = UUID.randomUUID();
    private static final UUID LE_1 = UUID.randomUUID();

    private static final UUID USER_REQUESTER = UUID.randomUUID();
    private static final UUID USER_MGR_1 = UUID.randomUUID();
    private static final UUID USER_MGR_2 = UUID.randomUUID();
    private static final UUID USER_DIR_ORG = UUID.randomUUID();
    private static final UUID USER_OTHER_FAC = UUID.randomUUID();

    private InMemoryApprovalStore store;
    private RecordingHandler handler;
    private List<ApprovalRequestedEvent> publishedEvents;
    private ApprovalServiceImpl service;

    @BeforeEach
    void setup() {
        store = new InMemoryApprovalStore();
        handler = new RecordingHandler();
        publishedEvents = new ArrayList<>();
        ScopeCatalog catalog = new ScopeCatalog() {
            @Override public Set<UUID> allFactories() { return Set.of(FAC_A, FAC_B); }
            @Override public Set<UUID> factoriesOfLegalEntity(UUID id) { return LE_1.equals(id) ? Set.of(FAC_A, FAC_B) : Set.of(); }
            @Override public Optional<UUID> factoryOfWarehouse(UUID id) { return WH_A1.equals(id) ? Optional.of(FAC_A) : Optional.empty(); }
        };
        ScopeGuard guard = new ScopeGuard();
        FactoryDirectory factories = id -> FAC_A.equals(id)
                ? Optional.of(new FactoryDirectory.FactoryRef(FAC_A, "FA", "UTC", LE_1, "LE1"))
                : Optional.empty();
        AuditService audit = mock(AuditService.class);
        ApplicationEventPublisher publisher = ev -> {
            if (ev instanceof ApprovalRequestedEvent are) {
                publishedEvents.add(are);
            }
        };
        Clock clock = Clock.fixed(Instant.parse("2026-12-15T10:00:00Z"), ZoneOffset.UTC);
        ObjectProvider<ApprovalOutcomeHandler> provider = mock(ObjectProvider.class);
        org.mockito.Mockito.when(provider.stream()).thenAnswer(inv -> List.<ApprovalOutcomeHandler>of(handler).stream());
        service = new ApprovalServiceImpl(store, guard, factories, audit, publisher, clock, provider);
        this.catalog = catalog;
    }

    private ScopeCatalog catalog;

    @AfterEach
    void cleanup() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void twoStepThresholdPolicySkipsStep2ForSmallQtyAndRequiresStep2ForLargeQty() {
        seedTwoStepAdjustmentPolicy(false);

        // Small submission: qty_abs = 50 -> Step 2 condition (qty_abs > 100) is SKIPPED
        UUID docSmall = UUID.randomUUID();
        asUser(USER_REQUESTER, List.of(grant("INV_ADJUST", "WAREHOUSE", WH_A1), grant("APPROVAL_VIEW", "WAREHOUSE", WH_A1)));
        ApprovalRequestResponse rSmall = service.submit(new ApprovalSubmitCommand(
                "ADJUSTMENT", docSmall, "ADJ-001", FAC_A, WH_A1, USER_REQUESTER, Map.of("qty_abs", 50), null));
        assertThat(rSmall.status()).isEqualTo("PENDING");
        assertThat(rSmall.steps()).extracting(ApprovalDtos.ApprovalStepResponse::status)
                .containsExactly("ACTIVE", "SKIPPED");

        asUser(USER_MGR_1, List.of(grant("INV_ADJUST_APPROVE", "WAREHOUSE", WH_A1), grant("APPROVAL_VIEW", "WAREHOUSE", WH_A1)));
        ApprovalRequestResponse approvedSmall = service.approve(rSmall.id(), "ok", "WEB", UUID.randomUUID());
        assertThat(approvedSmall.status()).isEqualTo("APPROVED");
        assertThat(handler.approvedDocs).containsExactly(docSmall);

        // Large submission: qty_abs = 250 -> Step 2 is WAITING, then ACTIVE after Step 1 approval
        handler.approvedDocs.clear();
        UUID docLarge = UUID.randomUUID();
        asUser(USER_REQUESTER, List.of(grant("INV_ADJUST", "WAREHOUSE", WH_A1), grant("APPROVAL_VIEW", "WAREHOUSE", WH_A1)));
        ApprovalRequestResponse rLarge = service.submit(new ApprovalSubmitCommand(
                "ADJUSTMENT", docLarge, "ADJ-002", FAC_A, WH_A1, USER_REQUESTER, Map.of("qty_abs", 250), null));
        assertThat(rLarge.steps()).extracting(ApprovalDtos.ApprovalStepResponse::status)
                .containsExactly("ACTIVE", "WAITING");

        asUser(USER_MGR_1, List.of(grant("INV_ADJUST_APPROVE", "WAREHOUSE", WH_A1), grant("APPROVAL_VIEW", "WAREHOUSE", WH_A1)));
        ApprovalRequestResponse mid = service.approve(rLarge.id(), "mgr ok", "MOBILE", UUID.randomUUID());
        assertThat(mid.status()).isEqualTo("PENDING");
        assertThat(mid.currentStepNo()).isEqualTo(2);
        assertThat(handler.approvedDocs).isEmpty();

        asUser(USER_DIR_ORG, List.of(grant("INV_ADJUST_APPROVE", "ORG", null), grant("APPROVAL_VIEW", "ORG", null)));
        ApprovalRequestResponse done = service.approve(rLarge.id(), "director ok", "WEB", UUID.randomUUID());
        assertThat(done.status()).isEqualTo("APPROVED");
        assertThat(handler.approvedDocs).containsExactly(docLarge);
    }

    @Test
    void enforcesFourEyesAndDisallowsSameApproverAcrossStepsUnlessAllowed() {
        seedTwoStepAdjustmentPolicy(false);
        UUID doc = UUID.randomUUID();
        asUser(USER_REQUESTER, List.of(grant("INV_ADJUST", "ORG", null), grant("INV_ADJUST_APPROVE", "ORG", null), grant("APPROVAL_VIEW", "ORG", null)));
        ApprovalRequestResponse req = service.submit(new ApprovalSubmitCommand(
                "ADJUSTMENT", doc, "ADJ-003", FAC_A, WH_A1, USER_REQUESTER, Map.of("qty_abs", 200), null));

        // Requester cannot approve own submission and inbox is empty for them
        assertThat(service.inbox(null, null, 50)).isEmpty();
        assertThatThrownBy(() -> service.approve(req.id(), "self", "WEB", UUID.randomUUID()))
                .isInstanceOf(AccessDeniedException.class);

        // User with ORG permission approves step 1 -> denied on step 2 when allow_same_approver=false
        asUser(USER_DIR_ORG, List.of(grant("INV_ADJUST_APPROVE", "ORG", null), grant("APPROVAL_VIEW", "ORG", null)));
        service.approve(req.id(), "step1", "WEB", UUID.randomUUID());
        assertThat(service.inbox(null, null, 50)).isEmpty();
        assertThatThrownBy(() -> service.approve(req.id(), "step2", "WEB", UUID.randomUUID()))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void parallelStepRequiresMinApprovalsAndBlocksDuplicateVote() {
        UUID policyId = UUID.randomUUID();
        store.policies.put(policyId, new ApprovalStore.PolicyRecord(
                policyId, "ADJUSTMENT", "Parallel Policy", 1, "ACTIVE", "ORG", null, false, null, null,
                Instant.now(), Instant.now(),
                List.of(new ApprovalStore.PolicyStepRecord(
                        UUID.randomUUID(), policyId, 1, "Dual Signoff", "PARALLEL_ALL",
                        "INV_ADJUST_APPROVE", "DOCUMENT_LOCATION", 2, null, List.of()))));

        UUID doc = UUID.randomUUID();
        asUser(USER_REQUESTER, List.of(grant("INV_ADJUST", "FACTORY", FAC_A), grant("APPROVAL_VIEW", "FACTORY", FAC_A)));
        ApprovalRequestResponse req = service.submit(new ApprovalSubmitCommand(
                "ADJUSTMENT", doc, "ADJ-004", FAC_A, WH_A1, USER_REQUESTER, Map.of("qty_abs", 10), null));

        asUser(USER_MGR_1, List.of(grant("INV_ADJUST_APPROVE", "FACTORY", FAC_A), grant("APPROVAL_VIEW", "FACTORY", FAC_A)));
        ApprovalRequestResponse afterFirst = service.approve(req.id(), "1st", "WEB", UUID.randomUUID());
        assertThat(afterFirst.status()).isEqualTo("PENDING");
        assertThat(handler.approvedDocs).isEmpty();
        assertThatThrownBy(() -> service.approve(req.id(), "dup", "WEB", UUID.randomUUID()))
                .isInstanceOf(ConflictException.class);

        asUser(USER_MGR_2, List.of(grant("INV_ADJUST_APPROVE", "FACTORY", FAC_A), grant("APPROVAL_VIEW", "FACTORY", FAC_A)));
        ApprovalRequestResponse afterSecond = service.approve(req.id(), "2nd", "WEB", UUID.randomUUID());
        assertThat(afterSecond.status()).isEqualTo("APPROVED");
        assertThat(handler.approvedDocs).containsExactly(doc);
    }

    @Test
    void rejectionSupersedesPriorRequestOnResubmitAndEnforcesOutOfScopeAndIdempotency() {
        seedSingleStepPolicy();
        UUID doc = UUID.randomUUID();
        asUser(USER_REQUESTER, List.of(grant("INV_ADJUST", "FACTORY", FAC_A), grant("APPROVAL_VIEW", "FACTORY", FAC_A)));
        ApprovalRequestResponse first = service.submit(new ApprovalSubmitCommand(
                "ADJUSTMENT", doc, "ADJ-005", FAC_A, WH_A1, USER_REQUESTER, Map.of("qty_abs", 15), null));

        // Out-of-scope approver sees empty inbox and gets 403
        asUser(USER_OTHER_FAC, List.of(grant("INV_ADJUST_APPROVE", "FACTORY", FAC_B), grant("APPROVAL_VIEW", "FACTORY", FAC_B)));
        assertThat(service.inbox(null, null, 50)).isEmpty();
        assertThatThrownBy(() -> service.approve(first.id(), "wrong fac", "WEB", UUID.randomUUID()))
                .isInstanceOf(AccessDeniedException.class);

        // Reject with valid approver
        asUser(USER_MGR_1, List.of(grant("INV_ADJUST_APPROVE", "FACTORY", FAC_A), grant("APPROVAL_VIEW", "FACTORY", FAC_A)));
        assertThatThrownBy(() -> service.reject(first.id(), "   ", "WEB", UUID.randomUUID()))
                .isInstanceOf(BusinessRuleException.class);
        ApprovalRequestResponse rejected = service.reject(first.id(), "bad count", "WEB", UUID.randomUUID());
        assertThat(rejected.status()).isEqualTo("REJECTED");
        assertThat(handler.rejectedDocs).containsExactly(doc);

        // Resubmit supersedes previous request
        asUser(USER_REQUESTER, List.of(grant("INV_ADJUST", "FACTORY", FAC_A), grant("APPROVAL_VIEW", "FACTORY", FAC_A)));
        ApprovalRequestResponse resubmitted = service.submit(new ApprovalSubmitCommand(
                "ADJUSTMENT", doc, "ADJ-005", FAC_A, WH_A1, USER_REQUESTER, Map.of("qty_abs", 15), null));
        assertThat(service.get(first.id()).status()).isEqualTo("SUPERSEDED");
        assertThat(resubmitted.history()).extracting(ApprovalDtos.ApprovalHistoryResponse::event)
                .contains("RESUBMITTED", "STEP_ACTIVATED");

        // Idempotent approval replay does not fire handler twice
        UUID cmd = UUID.randomUUID();
        asUser(USER_MGR_1, List.of(grant("INV_ADJUST_APPROVE", "FACTORY", FAC_A), grant("APPROVAL_VIEW", "FACTORY", FAC_A)));
        ApprovalRequestResponse a1 = service.approve(resubmitted.id(), "ok", "WEB", cmd);
        ApprovalRequestResponse a2 = service.approve(resubmitted.id(), "ok", "WEB", cmd);
        assertThat(a1.status()).isEqualTo("APPROVED");
        assertThat(a2.status()).isEqualTo("APPROVED");
        assertThat(handler.approvedCount.get()).isEqualTo(1);
    }

    @Test
    void cancellationAndPolicyVersioningIsolation() {
        seedSingleStepPolicy();
        UUID doc = UUID.randomUUID();
        asUser(USER_REQUESTER, List.of(grant("INV_ADJUST", "FACTORY", FAC_A), grant("APPROVAL_VIEW", "FACTORY", FAC_A)));
        ApprovalRequestResponse req = service.submit(new ApprovalSubmitCommand(
                "ADJUSTMENT", doc, "ADJ-006", FAC_A, WH_A1, USER_REQUESTER, Map.of(), null));

        // Retire old policy while request is pending and replace with new 2-step policy
        seedTwoStepAdjustmentPolicy(false);

        // Non-requester cannot cancel without APPROVAL_POLICY_MANAGE
        asUser(USER_MGR_1, List.of(grant("INV_ADJUST_APPROVE", "FACTORY", FAC_A), grant("APPROVAL_VIEW", "FACTORY", FAC_A)));
        assertThatThrownBy(() -> service.cancel(req.id(), "steal"))
                .isInstanceOf(AccessDeniedException.class);

        // Request still retains 1-step snapshot until cancelled by requester
        ApprovalRequestResponse snapshot = service.get(req.id());
        assertThat(snapshot.steps()).hasSize(1);

        asUser(USER_REQUESTER, List.of(grant("INV_ADJUST", "FACTORY", FAC_A), grant("APPROVAL_VIEW", "FACTORY", FAC_A)));
        ApprovalRequestResponse cancelled = service.cancel(req.id(), "not needed");
        assertThat(cancelled.status()).isEqualTo("CANCELLED");
        assertThat(handler.cancelledDocs).containsExactly(doc);
    }

    private void seedSingleStepPolicy() {
        UUID policyId = UUID.randomUUID();
        store.policies.put(policyId, new ApprovalStore.PolicyRecord(
                policyId, "ADJUSTMENT", "Single Step", 1, "ACTIVE", "ORG", null, false, null, null,
                Instant.now(), Instant.now(),
                List.of(new ApprovalStore.PolicyStepRecord(
                        UUID.randomUUID(), policyId, 1, "Warehouse Approval", "SEQUENTIAL",
                        "INV_ADJUST_APPROVE", "DOCUMENT_LOCATION", 1, null, List.of()))));
    }

    private void seedTwoStepAdjustmentPolicy(boolean allowSameApprover) {
        store.policies.replaceAll((k, p) -> "ADJUSTMENT".equals(p.docType()) && "ACTIVE".equals(p.status())
                ? new ApprovalStore.PolicyRecord(p.id(), p.docType(), p.name(), p.version(), "RETIRED", p.scopeType(),
                p.scopeId(), p.allowSameApprover(), p.validFrom(), p.validTo(), p.createdAt(), p.updatedAt(), p.steps())
                : p);
        UUID policyId = UUID.randomUUID();
        store.policies.put(policyId, new ApprovalStore.PolicyRecord(
                policyId, "ADJUSTMENT", "2-Step Qty Policy", 2, "ACTIVE", "ORG", null, allowSameApprover, null, null,
                Instant.now(), Instant.now(),
                List.of(
                        new ApprovalStore.PolicyStepRecord(
                                UUID.randomUUID(), policyId, 1, "Warehouse Manager", "SEQUENTIAL",
                                "INV_ADJUST_APPROVE", "DOCUMENT_LOCATION", 1, null, List.of()),
                        new ApprovalStore.PolicyStepRecord(
                                UUID.randomUUID(), policyId, 2, "Operations Director", "SEQUENTIAL",
                                "INV_ADJUST_APPROVE", "ORG", 1,
                                Map.of("field", "qty_abs", "op", "gt", "value", 100), List.of()))));
    }

    private static ScopeGrantView grant(String perm, String scopeType, UUID scopeId) {
        return new ScopeGrantView(perm, scopeType, scopeId);
    }

    private void asUser(UUID staffId, List<ScopeGrantView> grants) {
        ScopeContext ctx = ScopeContext.of(grants, catalog);
        PmsPrincipal principal = new PmsPrincipal(staffId, "test", staffId.toString(), ctx.permissions(), ctx);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, List.of()));
    }

    private static final class RecordingHandler implements ApprovalOutcomeHandler {
        final List<UUID> approvedDocs = new ArrayList<>();
        final List<UUID> rejectedDocs = new ArrayList<>();
        final List<UUID> cancelledDocs = new ArrayList<>();
        final AtomicInteger approvedCount = new AtomicInteger();

        @Override public boolean supports(String docType) { return "ADJUSTMENT".equals(docType); }
        @Override public void onApproved(UUID docId, UUID decidedBy, String note) {
            approvedDocs.add(docId);
            approvedCount.incrementAndGet();
        }
        @Override public void onRejected(UUID docId, UUID decidedBy, String reason) { rejectedDocs.add(docId); }
        @Override public void onCancelled(UUID docId, UUID actorId) { cancelledDocs.add(docId); }
    }

    private static final class InMemoryApprovalStore implements ApprovalStore {
        final Map<UUID, PolicyRecord> policies = new LinkedHashMap<>();
        final Map<UUID, RequestRecord> requests = new LinkedHashMap<>();
        final Map<UUID, List<RequestStepRecord>> stepsByReq = new LinkedHashMap<>();
        final List<DecisionRecord> decisions = new ArrayList<>();
        final List<HistoryRecord> histories = new ArrayList<>();

        @Override public List<PolicyRecord> listPolicies(String docType, String status) {
            return policies.values().stream()
                    .filter(p -> docType == null || p.docType().equalsIgnoreCase(docType))
                    .filter(p -> status == null || p.status().equalsIgnoreCase(status))
                    .toList();
        }
        @Override public Optional<PolicyRecord> findPolicy(UUID id) { return Optional.ofNullable(policies.get(id)); }
        @Override public Optional<PolicyRecord> lockPolicy(UUID id) { return findPolicy(id); }
        @Override public List<PolicyRecord> findActivePoliciesForDocType(String docType, Instant at) {
            return policies.values().stream()
                    .filter(p -> p.docType().equals(docType) && "ACTIVE".equals(p.status()))
                    .sorted(Comparator.comparingInt(PolicyRecord::version).reversed())
                    .toList();
        }
        @Override public PolicyRecord insertPolicy(PolicyRecord policy, UUID actorId) {
            policies.put(policy.id(), policy);
            return policy;
        }
        @Override public PolicyRecord updatePolicyDraft(PolicyRecord policy, UUID actorId) {
            policies.put(policy.id(), policy);
            return policy;
        }
        @Override public void updatePolicyStatus(UUID id, String status, UUID actorId, Instant now) {
            PolicyRecord p = policies.get(id);
            policies.put(id, new PolicyRecord(p.id(), p.docType(), p.name(), p.version(), status, p.scopeType(),
                    p.scopeId(), p.allowSameApprover(), p.validFrom(), p.validTo(), p.createdAt(), now, p.steps()));
        }
        @Override public Optional<RequestRecord> findRequest(UUID id) { return Optional.ofNullable(requests.get(id)); }
        @Override public Optional<RequestRecord> lockRequest(UUID id) { return findRequest(id); }
        @Override public Optional<RequestRecord> findRequestByCommandId(UUID commandId) {
            return requests.values().stream().filter(r -> commandId.equals(r.commandId())).findFirst();
        }
        @Override public Optional<RequestRecord> findPendingByDocumentForUpdate(String docType, UUID docId) {
            return requests.values().stream()
                    .filter(r -> r.docType().equals(docType) && r.docId().equals(docId) && "PENDING".equals(r.status()))
                    .findFirst();
        }
        @Override public List<RequestRecord> findByDocumentForUpdate(String docType, UUID docId) {
            return requests.values().stream()
                    .filter(r -> r.docType().equals(docType) && r.docId().equals(docId))
                    .toList();
        }
        @Override public List<RequestRecord> findRequests(String docType, UUID docId, String status, int limit) {
            return requests.values().stream()
                    .filter(r -> docType == null || r.docType().equalsIgnoreCase(docType))
                    .filter(r -> docId == null || r.docId().equals(docId))
                    .filter(r -> status == null || r.status().equalsIgnoreCase(status))
                    .limit(limit).toList();
        }
        @Override public List<RequestRecord> findPendingRequests(String docType, UUID factoryId, int limit) {
            return requests.values().stream()
                    .filter(r -> "PENDING".equals(r.status()))
                    .filter(r -> docType == null || r.docType().equalsIgnoreCase(docType))
                    .filter(r -> factoryId == null || factoryId.equals(r.factoryId()))
                    .limit(limit).toList();
        }
        @Override public RequestRecord insertRequest(RequestRecord req) {
            requests.put(req.id(), req);
            return req;
        }
        @Override public void updateRequestState(UUID requestId, String status, int currentStepNo, String resolutionNote, Instant resolvedAt) {
            RequestRecord r = requests.get(requestId);
            requests.put(requestId, new RequestRecord(r.id(), r.policyId(), r.policyVersion(), r.docType(), r.docId(), r.docNo(),
                    r.factoryId(), r.warehouseId(), r.requestedBy(), r.requestedAt(), status, currentStepNo,
                    r.metrics(), resolutionNote, resolvedAt, r.commandId()));
        }
        @Override public List<RequestStepRecord> findSteps(UUID requestId) {
            return stepsByReq.getOrDefault(requestId, List.of());
        }
        @Override public void insertRequestSteps(List<RequestStepRecord> steps) {
            if (!steps.isEmpty()) {
                stepsByReq.put(steps.get(0).requestId(), new ArrayList<>(steps));
            }
        }
        @Override public void updateRequestStepState(UUID stepId, String status, Instant activatedAt, Instant completedAt) {
            for (var entry : stepsByReq.entrySet()) {
                List<RequestStepRecord> list = entry.getValue();
                for (int i = 0; i < list.size(); i++) {
                    RequestStepRecord s = list.get(i);
                    if (s.id().equals(stepId)) {
                        list.set(i, new RequestStepRecord(s.id(), s.requestId(), s.policyStepId(), s.stepNo(), s.name(),
                                s.mode(), s.approverPermission(), s.approverScopeRule(), s.minApprovals(),
                                status, activatedAt, completedAt));
                        return;
                    }
                }
            }
        }
        @Override public Optional<DecisionLookup> findDecisionByCommandId(UUID commandId) {
            return decisions.stream().filter(d -> commandId.equals(d.commandId()))
                    .findFirst()
                    .map(d -> {
                        UUID reqId = stepsByReq.values().stream().flatMap(List::stream)
                                .filter(s -> s.id().equals(d.requestStepId()))
                                .map(RequestStepRecord::requestId).findFirst().orElse(null);
                        return new DecisionLookup(d.id(), reqId, d.requestStepId(), d.decidedBy(), d.decision());
                    });
        }
        @Override public List<DecisionRecord> findDecisionsByRequest(UUID requestId) {
            Set<UUID> stepIds = stepsByReq.getOrDefault(requestId, List.of()).stream()
                    .map(RequestStepRecord::id).collect(java.util.stream.Collectors.toSet());
            return decisions.stream().filter(d -> stepIds.contains(d.requestStepId())).toList();
        }
        @Override public DecisionRecord insertDecision(DecisionRecord decision) {
            decisions.add(decision);
            return decision;
        }
        @Override public List<HistoryRecord> findHistory(UUID requestId) {
            return histories.stream().filter(h -> h.requestId().equals(requestId)).toList();
        }
        @Override public void appendHistory(HistoryRecord history) { histories.add(history); }
        @Override public List<PolicyStepApproverRecord> findStepApprovers(UUID policyStepId) { return List.of(); }
    }
}
