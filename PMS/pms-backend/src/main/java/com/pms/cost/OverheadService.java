package com.pms.cost;

import com.pms.platform.audit.AuditService;
import com.pms.platform.events.ApprovalRequestedEvent;
import com.pms.platform.scope.FactoryDirectory;
import com.pms.platform.web.BusinessRuleException;
import com.pms.platform.web.ConflictException;
import com.pms.platform.web.NotFoundException;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
class OverheadService {

    private final OverheadPoolRepository pools;
    private final OverheadAllocationRuleRepository rules;
    private final CostSupportService support;
    private final AuditService audit;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    OverheadService(OverheadPoolRepository pools, OverheadAllocationRuleRepository rules,
                    CostSupportService support, AuditService audit,
                    ApplicationEventPublisher events, Clock clock) {
        this.pools = pools;
        this.rules = rules;
        this.support = support;
        this.audit = audit;
        this.events = events;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    List<OverheadPoolResponse> listPools(UUID factoryId) {
        Set<UUID> factories = support.readableFactories(factoryId);
        if (factories.isEmpty()) {
            return List.of();
        }
        return pools.findByFactoryIdInOrderByCodeAsc(factories).stream()
                .map(OverheadService::toPoolResponse)
                .toList();
    }

    OverheadPoolResponse createPool(OverheadPoolRequest req) {
        support.requireFactory("COST_OVERHEAD_CONFIG", req.factoryId());
        FactoryDirectory.FactoryRef factory = support.requireFactoryRef(req.factoryId());
        if (factory.legalEntityId() == null) {
            throw new BusinessRuleException("Factory missing legal entity");
        }
        String code = req.code().trim().toUpperCase(Locale.ROOT);
        if (pools.existsByFactoryIdAndCodeIgnoreCase(req.factoryId(), code)) {
            throw new ConflictException("Overhead pool code already exists in factory: " + code);
        }
        OverheadPool p = new OverheadPool();
        p.setFactoryId(req.factoryId());
        p.setLegalEntityId(factory.legalEntityId());
        p.setCode(code);
        p.setName(req.name().trim());
        p.setActive(true);
        p = pools.saveAndFlush(p);

        OverheadPoolResponse res = toPoolResponse(p);
        audit.record("OVERHEAD_POOL_CREATED", "overhead_pool", p.getId(), p.getFactoryId(), null, res);
        return res;
    }

    OverheadPoolResponse setPoolActive(UUID poolId, boolean active) {
        OverheadPool p = findPool(poolId);
        support.requireFactory("COST_OVERHEAD_CONFIG", p.getFactoryId());
        OverheadPoolResponse before = toPoolResponse(p);
        p.setActive(active);
        p = pools.saveAndFlush(p);
        OverheadPoolResponse after = toPoolResponse(p);
        audit.record("OVERHEAD_POOL_UPDATED", "overhead_pool", p.getId(), p.getFactoryId(), before, after);
        return after;
    }

    @Transactional(readOnly = true)
    List<OverheadRuleResponse> listRules(UUID factoryId, UUID poolId, String status) {
        Set<UUID> factories = support.readableFactories(factoryId);
        if (factories.isEmpty()) {
            return List.of();
        }
        Map<UUID, OverheadPool> poolMap = pools.findByFactoryIdInOrderByCodeAsc(factories).stream()
                .collect(Collectors.toMap(OverheadPool::getId, p -> p));
        if (poolMap.isEmpty()) {
            return List.of();
        }
        if (poolId != null && !poolMap.containsKey(poolId)) {
            OverheadPool target = findPool(poolId);
            support.requireFactory("COST_VIEW", target.getFactoryId());
            return List.of();
        }
        Set<UUID> targetPoolIds = poolId == null ? poolMap.keySet() : Set.of(poolId);
        CostLifecycleStatus statusFilter = status == null || status.isBlank() ? null : parseStatus(status);
        return rules.findByPoolIdInOrderByRuleNoDesc(targetPoolIds).stream()
                .filter(r -> statusFilter == null || r.getStatus() == statusFilter)
                .map(r -> toRuleResponse(r, poolMap.get(r.getPoolId())))
                .toList();
    }

    @Transactional(readOnly = true)
    List<LifecycleHistoryResponse> ruleHistory(UUID ruleId) {
        OverheadAllocationRule rule = findRule(ruleId);
        OverheadPool pool = findPool(rule.getPoolId());
        support.requireFactory("COST_VIEW", pool.getFactoryId());
        return support.history(CostLifecycleEntityType.OVERHEAD_RULE, ruleId);
    }

    OverheadRuleResponse createRule(UUID poolId, OverheadRuleRequest req) {
        OverheadPool pool = findPool(poolId);
        support.requireFactory("COST_OVERHEAD_CONFIG", pool.getFactoryId());
        if (!pool.isActive()) {
            throw new BusinessRuleException("Cannot add allocation rule to an inactive overhead pool");
        }
        OverheadAllocationBasis basis = parseBasis(req.allocationBasis());
        String currency = CostValidation.requireCurrencyIdr(req.currency());
        int nextNo = rules.maxRuleNo(poolId) + 1;

        OverheadAllocationRule rule = new OverheadAllocationRule();
        rule.setPoolId(poolId);
        rule.setRuleNo(nextNo);
        rule.setAllocationBasis(basis);
        rule.setRatePerBasisUnit(CostValidation.scaled(req.ratePerBasisUnit()));
        rule.setCurrency(currency);
        rule.setEffectiveFrom(req.effectiveFrom());
        rule.setStatus(CostLifecycleStatus.DRAFT);
        rule = rules.saveAndFlush(rule);

        support.recordLifecycle(CostLifecycleEntityType.OVERHEAD_RULE, rule.getId(), null, CostLifecycleStatus.DRAFT,
                support.currentActor(), null);
        OverheadRuleResponse res = toRuleResponse(rule, pool);
        audit.record("OVERHEAD_RULE_CREATED", "overhead_allocation_rule", rule.getId(), pool.getFactoryId(), null, res);
        return res;
    }

    OverheadRuleResponse updateRule(UUID ruleId, OverheadRuleRequest req) {
        OverheadAllocationRule rule = findRule(ruleId);
        OverheadPool pool = findPool(rule.getPoolId());
        support.requireFactory("COST_OVERHEAD_CONFIG", pool.getFactoryId());
        CostValidation.requireStatus(rule.getStatus(), CostLifecycleStatus.DRAFT, "edit overhead rule");

        OverheadRuleResponse before = toRuleResponse(rule, pool);
        rule.setAllocationBasis(parseBasis(req.allocationBasis()));
        rule.setRatePerBasisUnit(CostValidation.scaled(req.ratePerBasisUnit()));
        rule.setCurrency(CostValidation.requireCurrencyIdr(req.currency()));
        rule.setEffectiveFrom(req.effectiveFrom());
        rule = rules.saveAndFlush(rule);

        OverheadRuleResponse after = toRuleResponse(rule, pool);
        audit.record("OVERHEAD_RULE_UPDATED", "overhead_allocation_rule", rule.getId(), pool.getFactoryId(), before, after);
        return after;
    }

    OverheadRuleResponse submitRule(UUID ruleId) {
        OverheadAllocationRule rule = findRule(ruleId);
        OverheadPool pool = findPool(rule.getPoolId());
        support.requireFactory("COST_OVERHEAD_CONFIG", pool.getFactoryId());
        CostValidation.requireStatus(rule.getStatus(), CostLifecycleStatus.DRAFT, "submit overhead rule");

        UUID actor = support.currentActor();
        rule.setPreparedBy(actor);
        rule.setSubmittedAt(clock.instant());
        rule.setRejectionReason(null);
        rule.setContentHash(CostValidation.hashOverheadRule(rule.getPoolId(), rule.getRuleNo(),
                rule.getAllocationBasis(), rule.getRatePerBasisUnit(), rule.getCurrency(), rule.getEffectiveFrom()));
        rule.setStatus(CostLifecycleStatus.SUBMITTED);
        rule = rules.saveAndFlush(rule);

        support.recordLifecycle(CostLifecycleEntityType.OVERHEAD_RULE, rule.getId(), CostLifecycleStatus.DRAFT,
                CostLifecycleStatus.SUBMITTED, actor, null);
        OverheadRuleResponse res = toRuleResponse(rule, pool);
        audit.record("OVERHEAD_RULE_SUBMITTED", "overhead_allocation_rule", rule.getId(), pool.getFactoryId(), null, res);
        events.publishEvent(new ApprovalRequestedEvent("OVERHEAD_RULE", rule.getId(),
                pool.getCode() + " #" + rule.getRuleNo(), pool.getFactoryId(), "COST_STD_APPROVE", actor));
        return res;
    }

    OverheadRuleResponse approveRule(UUID ruleId) {
        OverheadAllocationRule rule = findRule(ruleId);
        OverheadPool pool = findPool(rule.getPoolId());
        support.requireFactory("COST_STD_APPROVE", pool.getFactoryId());
        CostValidation.requireStatus(rule.getStatus(), CostLifecycleStatus.SUBMITTED, "approve overhead rule");
        UUID actor = support.currentActor();
        CostValidation.requireDifferentActors(rule.getPreparedBy(), actor, "approve");

        String expectedHash = CostValidation.hashOverheadRule(rule.getPoolId(), rule.getRuleNo(),
                rule.getAllocationBasis(), rule.getRatePerBasisUnit(), rule.getCurrency(), rule.getEffectiveFrom());
        if (!expectedHash.equals(rule.getContentHash())) {
            throw new BusinessRuleException("Content hash mismatch on overhead rule " + rule.getId());
        }

        LocalDate today = LocalDate.now(clock);
        boolean activateNow = !rule.getEffectiveFrom().isAfter(today);
        if (activateNow) {
            supersedeCurrentEffective(rule, actor);
        }
        rule.setApprovedBy(actor);
        rule.setApprovedAt(clock.instant());
        rule.setStatus(activateNow ? CostLifecycleStatus.EFFECTIVE : CostLifecycleStatus.APPROVED);
        rule = rules.saveAndFlush(rule);

        if (activateNow) {
            support.recordLifecycle(CostLifecycleEntityType.OVERHEAD_RULE, rule.getId(), CostLifecycleStatus.SUBMITTED,
                    CostLifecycleStatus.APPROVED, actor, null);
            support.recordLifecycle(CostLifecycleEntityType.OVERHEAD_RULE, rule.getId(), CostLifecycleStatus.APPROVED,
                    CostLifecycleStatus.EFFECTIVE, actor, "Effective immediately on approval");
        } else {
            support.recordLifecycle(CostLifecycleEntityType.OVERHEAD_RULE, rule.getId(), CostLifecycleStatus.SUBMITTED,
                    CostLifecycleStatus.APPROVED, actor, null);
        }
        OverheadRuleResponse res = toRuleResponse(rule, pool);
        audit.record("OVERHEAD_RULE_APPROVED", "overhead_allocation_rule", rule.getId(), pool.getFactoryId(), null, res);
        return res;
    }

    OverheadRuleResponse rejectRule(UUID ruleId, RejectRequest req) {
        OverheadAllocationRule rule = findRule(ruleId);
        OverheadPool pool = findPool(rule.getPoolId());
        support.requireFactory("COST_STD_APPROVE", pool.getFactoryId());
        CostValidation.requireStatus(rule.getStatus(), CostLifecycleStatus.SUBMITTED, "reject overhead rule");
        UUID actor = support.currentActor();
        CostValidation.requireDifferentActors(rule.getPreparedBy(), actor, "reject");

        rule.setStatus(CostLifecycleStatus.DRAFT);
        rule.setRejectionReason(req.reason().trim());
        rule = rules.saveAndFlush(rule);

        support.recordLifecycle(CostLifecycleEntityType.OVERHEAD_RULE, rule.getId(), CostLifecycleStatus.SUBMITTED,
                CostLifecycleStatus.DRAFT, actor, req.reason().trim());
        OverheadRuleResponse res = toRuleResponse(rule, pool);
        audit.record("OVERHEAD_RULE_REJECTED", "overhead_allocation_rule", rule.getId(), pool.getFactoryId(), null, res);
        return res;
    }

    int activateDueRules(LocalDate today) {
        int activated = 0;
        for (OverheadAllocationRule rule : rules.findDueForActivation(today)) {
            supersedeCurrentEffective(rule, null);
            rule.setStatus(CostLifecycleStatus.EFFECTIVE);
            rules.saveAndFlush(rule);
            support.recordLifecycle(CostLifecycleEntityType.OVERHEAD_RULE, rule.getId(), CostLifecycleStatus.APPROVED,
                    CostLifecycleStatus.EFFECTIVE, null, "Scheduled activation");
            activated++;
        }
        return activated;
    }

    private void supersedeCurrentEffective(OverheadAllocationRule activating, UUID actor) {
        for (OverheadAllocationRule old : rules.findByPoolIdAndStatusOrderByEffectiveFromDesc(
                activating.getPoolId(), CostLifecycleStatus.EFFECTIVE)) {
            if (!old.getId().equals(activating.getId()) && !old.getEffectiveFrom().isAfter(activating.getEffectiveFrom())) {
                old.setStatus(CostLifecycleStatus.SUPERSEDED);
                rules.saveAndFlush(old);
                support.recordLifecycle(CostLifecycleEntityType.OVERHEAD_RULE, old.getId(), CostLifecycleStatus.EFFECTIVE,
                        CostLifecycleStatus.SUPERSEDED, actor, "Superseded by rule #" + activating.getRuleNo());
            }
        }
    }

    private OverheadPool findPool(UUID id) {
        return pools.findById(id).orElseThrow(() -> new NotFoundException("Overhead pool not found"));
    }

    private OverheadAllocationRule findRule(UUID id) {
        return rules.findById(id).orElseThrow(() -> new NotFoundException("Overhead allocation rule not found"));
    }

    private static OverheadPoolResponse toPoolResponse(OverheadPool p) {
        return new OverheadPoolResponse(p.getId(), p.getFactoryId(), p.getLegalEntityId(),
                p.getCode(), p.getName(), p.isActive(), p.getVersion());
    }

    private static OverheadRuleResponse toRuleResponse(OverheadAllocationRule r, OverheadPool p) {
        return new OverheadRuleResponse(r.getId(), r.getPoolId(), p.getFactoryId(), p.getCode(), p.getName(),
                r.getRuleNo(), r.getAllocationBasis(), r.getRatePerBasisUnit(), r.getCurrency(), r.getEffectiveFrom(),
                r.getStatus(), r.getContentHash(), r.getPreparedBy(), r.getSubmittedAt(), r.getApprovedBy(),
                r.getApprovedAt(), r.getRejectionReason(), r.getVersion());
    }

    private static OverheadAllocationBasis parseBasis(String s) {
        try {
            return OverheadAllocationBasis.valueOf(s.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BusinessRuleException("Unknown overhead allocation basis: " + s);
        }
    }

    private static CostLifecycleStatus parseStatus(String s) {
        try {
            return CostLifecycleStatus.valueOf(s.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BusinessRuleException("Unknown lifecycle status: " + s);
        }
    }
}
