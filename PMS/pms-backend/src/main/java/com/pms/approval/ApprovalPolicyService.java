package com.pms.approval;

import com.pms.approval.ApprovalDtos.ApprovalPolicyRequest;
import com.pms.approval.ApprovalDtos.ApprovalPolicyResponse;
import com.pms.approval.ApprovalDtos.ApprovalPolicyStepRequest;
import com.pms.approval.ApprovalDtos.ApprovalPolicyStepResponse;
import com.pms.approval.ApprovalDtos.ApprovalStepApproverRequest;
import com.pms.approval.ApprovalDtos.ApprovalStepApproverResponse;
import com.pms.approval.ApprovalStore.PolicyRecord;
import com.pms.approval.ApprovalStore.PolicyStepApproverRecord;
import com.pms.approval.ApprovalStore.PolicyStepRecord;
import com.pms.platform.audit.AuditService;
import com.pms.platform.audit.AuditablePrincipal;
import com.pms.platform.scope.ScopeGuard;
import com.pms.platform.web.BusinessRuleException;
import com.pms.platform.web.ConflictException;
import com.pms.platform.web.NotFoundException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
class ApprovalPolicyService {

    private static final String MANAGE = "APPROVAL_POLICY_MANAGE";
    private static final Set<String> MODES = Set.of("SEQUENTIAL", "PARALLEL_ALL", "PARALLEL_ANY");
    private static final Set<String> SCOPE_RULES = Set.of("DOCUMENT_LOCATION", "ORG", "NAMED");
    private static final Set<String> POLICY_SCOPES = Set.of("ORG", "LEGAL_ENTITY", "FACTORY", "WAREHOUSE");

    private final ApprovalStore store;
    private final ScopeGuard scope;
    private final AuditService audit;
    private final Clock clock;

    ApprovalPolicyService(ApprovalStore store, ScopeGuard scope, AuditService audit, Clock clock) {
        this.store = store;
        this.scope = scope;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    List<ApprovalPolicyResponse> list(String docType, String status) {
        return store.listPolicies(docType, status).stream().map(this::toResponse).toList();
    }

    @Transactional(readOnly = true)
    ApprovalPolicyResponse get(UUID id) {
        return toResponse(store.findPolicy(id)
                .orElseThrow(() -> new NotFoundException("Approval policy not found")));
    }

    ApprovalPolicyResponse create(ApprovalPolicyRequest req) {
        requireOrgManage();
        PolicyRecord built = validateAndBuild(UUID.randomUUID(), "DRAFT", req);
        PolicyRecord saved = store.insertPolicy(built, currentStaff());
        ApprovalPolicyResponse res = toResponse(saved);
        audit.record("APPROVAL_POLICY_CREATED", "approval_policy", saved.id(), null, null, res);
        return res;
    }

    ApprovalPolicyResponse update(UUID id, ApprovalPolicyRequest req) {
        requireOrgManage();
        PolicyRecord existing = store.lockPolicy(id)
                .orElseThrow(() -> new NotFoundException("Approval policy not found"));
        if (!"DRAFT".equals(existing.status())) {
            throw new ConflictException("Only a DRAFT approval policy can be edited (current status: " + existing.status() + ")");
        }
        if (!existing.docType().equals(normUpper(req.docType()))) {
            throw new BusinessRuleException("The document type of a policy cannot change");
        }
        PolicyRecord built = validateAndBuild(id, "DRAFT", req);
        ApprovalPolicyResponse before = toResponse(existing);
        PolicyRecord saved = store.updatePolicyDraft(built, currentStaff());
        ApprovalPolicyResponse after = toResponse(saved);
        audit.record("APPROVAL_POLICY_UPDATED", "approval_policy", id, null, before, after);
        return after;
    }

    ApprovalPolicyResponse activate(UUID id) {
        requireOrgManage();
        PolicyRecord target = store.lockPolicy(id)
                .orElseThrow(() -> new NotFoundException("Approval policy not found"));
        if ("RETIRED".equals(target.status())) {
            throw new ConflictException("A retired policy cannot be re-activated; create a new version instead");
        }
        if ("ACTIVE".equals(target.status())) {
            return toResponse(target);
        }
        Instant now = Instant.now(clock);
        UUID me = currentStaff();
        List<PolicyRecord> sameDocPolicies = store.findActivePoliciesForDocType(target.docType(), now);
        for (PolicyRecord active : sameDocPolicies) {
            if (!active.id().equals(id)
                    && active.scopeType().equals(target.scopeType())
                    && Objects.equals(active.scopeId(), target.scopeId())) {
                store.updatePolicyStatus(active.id(), "RETIRED", me, now);
                audit.record("APPROVAL_POLICY_RETIRED", "approval_policy", active.id(), null, null,
                        Map.of("replacedBy", id.toString()));
            }
        }
        store.updatePolicyStatus(id, "ACTIVE", me, now);
        ApprovalPolicyResponse res = toResponse(store.findPolicy(id).orElseThrow());
        audit.record("APPROVAL_POLICY_ACTIVATED", "approval_policy", id, null, null, res);
        return res;
    }

    ApprovalPolicyResponse retire(UUID id) {
        requireOrgManage();
        PolicyRecord target = store.lockPolicy(id)
                .orElseThrow(() -> new NotFoundException("Approval policy not found"));
        if ("RETIRED".equals(target.status())) {
            return toResponse(target);
        }
        Instant now = Instant.now(clock);
        store.updatePolicyStatus(id, "RETIRED", currentStaff(), now);
        ApprovalPolicyResponse res = toResponse(store.findPolicy(id).orElseThrow());
        audit.record("APPROVAL_POLICY_RETIRED", "approval_policy", id, null, null, res);
        return res;
    }

    private PolicyRecord validateAndBuild(UUID id, String status, ApprovalPolicyRequest req) {
        String docType = normUpper(req.docType());
        String scopeType = req.scopeType() == null || req.scopeType().isBlank()
                ? "ORG"
                : normUpper(req.scopeType());
        if (!POLICY_SCOPES.contains(scopeType)) {
            throw new BusinessRuleException("Invalid policy scopeType: " + scopeType);
        }
        if ("ORG".equals(scopeType) && req.scopeId() != null) {
            throw new BusinessRuleException("ORG-scoped policy must not specify a scopeId");
        }
        if (!"ORG".equals(scopeType) && req.scopeId() == null) {
            throw new BusinessRuleException(scopeType + "-scoped policy requires a scopeId");
        }
        if (req.validFrom() != null && req.validTo() != null && !req.validTo().isAfter(req.validFrom())) {
            throw new BusinessRuleException("validTo must be after validFrom");
        }

        Set<Integer> seenSteps = new HashSet<>();
        List<PolicyStepRecord> steps = new ArrayList<>();
        for (ApprovalPolicyStepRequest sr : req.steps()) {
            if (!seenSteps.add(sr.stepNo())) {
                throw new BusinessRuleException("Duplicate stepNo: " + sr.stepNo());
            }
            String mode = normUpper(sr.mode());
            if (!MODES.contains(mode)) {
                throw new BusinessRuleException("Invalid step mode: " + mode);
            }
            String scopeRule = normUpper(sr.approverScopeRule());
            if (!SCOPE_RULES.contains(scopeRule)) {
                throw new BusinessRuleException("Invalid approverScopeRule: " + scopeRule);
            }
            String perm = blankToNull(sr.approverPermission());
            if (!"NAMED".equals(scopeRule) && perm == null) {
                throw new BusinessRuleException("Step " + sr.stepNo() + ": approverPermission is required unless approverScopeRule is NAMED");
            }
            ApprovalConditionEvaluator.validate(sr.condition());

            List<PolicyStepApproverRecord> approvers = new ArrayList<>();
            if (sr.approvers() != null) {
                for (ApprovalStepApproverRequest ar : sr.approvers()) {
                    if (ar.staffProfileId() == null && ar.roleId() == null) {
                        throw new BusinessRuleException("Step " + sr.stepNo() + ": approver must specify staffProfileId or roleId");
                    }
                    approvers.add(new PolicyStepApproverRecord(UUID.randomUUID(), null, ar.staffProfileId(), ar.roleId()));
                }
            }
            if ("NAMED".equals(scopeRule) && approvers.isEmpty()) {
                throw new BusinessRuleException("Step " + sr.stepNo() + ": NAMED approverScopeRule requires at least one named approver");
            }

            steps.add(new PolicyStepRecord(
                    UUID.randomUUID(), id, sr.stepNo(), sr.name().trim(), mode,
                    perm == null ? null : perm.toUpperCase(Locale.ROOT),
                    scopeRule, Math.max(1, sr.minApprovals()), sr.condition(), approvers));
        }

        Instant now = Instant.now(clock);
        return new PolicyRecord(id, docType, req.name().trim(), req.version(), status, scopeType, req.scopeId(),
                req.allowSameApprover(), req.validFrom(), req.validTo(), now, now, steps);
    }

    private ApprovalPolicyResponse toResponse(PolicyRecord p) {
        List<ApprovalPolicyStepResponse> stepDtos = p.steps().stream()
                .map(s -> new ApprovalPolicyStepResponse(
                        s.id(), s.stepNo(), s.name(), s.mode(), s.approverPermission(),
                        s.approverScopeRule(), s.minApprovals(), s.condition(),
                        s.approvers().stream()
                                .map(a -> new ApprovalStepApproverResponse(a.id(), a.staffProfileId(), a.roleId()))
                                .toList()))
                .toList();
        return new ApprovalPolicyResponse(
                p.id(), p.docType(), p.name(), p.version(), p.status(), p.scopeType(), p.scopeId(),
                p.allowSameApprover(), p.validFrom(), p.validTo(), p.createdAt(), p.updatedAt(), stepDtos);
    }

    private void requireOrgManage() {
        if (!scope.orgWide(MANAGE)) {
            throw new AccessDeniedException("Organization-wide " + MANAGE + " required");
        }
    }

    private static String normUpper(String s) {
        return s.trim().toUpperCase(Locale.ROOT);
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
