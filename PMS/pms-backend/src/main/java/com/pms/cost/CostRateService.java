package com.pms.cost;

import com.pms.platform.audit.AuditService;
import com.pms.platform.events.ApprovalRequestedEvent;
import com.pms.platform.scope.FactoryDirectory;
import com.pms.platform.scope.WorkstationDirectory;
import com.pms.platform.web.BusinessRuleException;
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
class CostRateService {

    private final CostRateRepository rates;
    private final WorkstationDirectory workstations;
    private final CostSupportService support;
    private final AuditService audit;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    CostRateService(CostRateRepository rates, WorkstationDirectory workstations,
                    CostSupportService support, AuditService audit,
                    ApplicationEventPublisher events, Clock clock) {
        this.rates = rates;
        this.workstations = workstations;
        this.support = support;
        this.audit = audit;
        this.events = events;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    List<CostRateResponse> list(UUID factoryId, String rateType, String status) {
        Set<UUID> factories = support.readableFactories(factoryId);
        if (factories.isEmpty()) {
            return List.of();
        }
        CostRateType typeFilter = rateType == null || rateType.isBlank() ? null : parseType(rateType);
        CostLifecycleStatus statusFilter = status == null || status.isBlank() ? null : parseStatus(status);
        Map<UUID, String> wsCodes = factories.stream()
                .flatMap(fid -> workstations.workstationsOfFactory(fid).stream())
                .collect(Collectors.toMap(WorkstationDirectory.WorkstationRef::id, WorkstationDirectory.WorkstationRef::code, (a, b) -> a));

        return rates.findByFactoryIdInOrderByEffectiveFromDescCreatedAtDesc(factories).stream()
                .filter(r -> typeFilter == null || r.getRateType() == typeFilter)
                .filter(r -> statusFilter == null || r.getStatus() == statusFilter)
                .map(r -> toResponse(r, r.getWorkstationId() == null ? null : wsCodes.get(r.getWorkstationId())))
                .toList();
    }

    @Transactional(readOnly = true)
    CostRateResponse effective(UUID factoryId, String rateType, UUID workstationId, LocalDate asOf) {
        support.requireFactory("COST_VIEW", factoryId);
        CostRateType type = parseType(rateType);
        LocalDate date = asOf == null ? LocalDate.now(clock) : asOf;
        CostRate found = null;
        if (workstationId != null) {
            found = rates.findEffectiveCandidates(factoryId, type, workstationId, date).stream().findFirst().orElse(null);
        }
        if (found == null) {
            found = rates.findEffectiveCandidates(factoryId, type, null, date).stream().findFirst()
                    .orElseThrow(() -> new NotFoundException("No effective " + type + " rate for factory " + factoryId + " on " + date));
        }
        return toResponse(found, workstationCode(found.getWorkstationId()));
    }

    @Transactional(readOnly = true)
    List<LifecycleHistoryResponse> history(UUID id) {
        CostRate rate = find(id);
        support.requireFactory("COST_VIEW", rate.getFactoryId());
        return support.history(CostLifecycleEntityType.COST_RATE, id);
    }

    CostRateResponse create(CostRateRequest req) {
        support.requireFactory("COST_RATE_MANAGE", req.factoryId());
        FactoryDirectory.FactoryRef factory = support.requireFactoryRef(req.factoryId());
        if (factory.legalEntityId() == null) {
            throw new BusinessRuleException("Factory missing legal entity");
        }
        CostRateType type = parseType(req.rateType());
        validateWorkstation(req.factoryId(), req.workstationId());
        String currency = CostValidation.requireCurrencyIdr(req.currency());

        CostRate r = new CostRate();
        r.setFactoryId(req.factoryId());
        r.setLegalEntityId(factory.legalEntityId());
        r.setRateType(type);
        r.setWorkstationId(req.workstationId());
        r.setRatePerHour(CostValidation.scaled(req.ratePerHour()));
        r.setCurrency(currency);
        r.setEffectiveFrom(req.effectiveFrom());
        r.setStatus(CostLifecycleStatus.DRAFT);
        r = rates.saveAndFlush(r);

        support.recordLifecycle(CostLifecycleEntityType.COST_RATE, r.getId(), null, CostLifecycleStatus.DRAFT,
                support.currentActor(), null);
        CostRateResponse res = toResponse(r, workstationCode(r.getWorkstationId()));
        audit.record("COST_RATE_CREATED", "cost_rate", r.getId(), r.getFactoryId(), null, res);
        return res;
    }

    CostRateResponse update(UUID id, CostRateUpdateRequest req) {
        CostRate r = find(id);
        support.requireFactory("COST_RATE_MANAGE", r.getFactoryId());
        CostValidation.requireStatus(r.getStatus(), CostLifecycleStatus.DRAFT, "edit rate");
        String currency = CostValidation.requireCurrencyIdr(req.currency());
        CostRateResponse before = toResponse(r, workstationCode(r.getWorkstationId()));

        r.setRatePerHour(CostValidation.scaled(req.ratePerHour()));
        r.setCurrency(currency);
        r.setEffectiveFrom(req.effectiveFrom());
        r = rates.saveAndFlush(r);

        CostRateResponse after = toResponse(r, workstationCode(r.getWorkstationId()));
        audit.record("COST_RATE_UPDATED", "cost_rate", r.getId(), r.getFactoryId(), before, after);
        return after;
    }

    CostRateResponse submit(UUID id) {
        CostRate r = find(id);
        support.requireFactory("COST_RATE_MANAGE", r.getFactoryId());
        CostValidation.requireStatus(r.getStatus(), CostLifecycleStatus.DRAFT, "submit rate");
        UUID actor = support.currentActor();
        r.setPreparedBy(actor);
        r.setSubmittedAt(clock.instant());
        r.setRejectionReason(null);
        r.setContentHash(CostValidation.hashCostRate(r.getFactoryId(), r.getLegalEntityId(), r.getRateType(),
                r.getWorkstationId(), r.getRatePerHour(), r.getCurrency(), r.getEffectiveFrom()));
        r.setStatus(CostLifecycleStatus.SUBMITTED);
        r = rates.saveAndFlush(r);

        support.recordLifecycle(CostLifecycleEntityType.COST_RATE, r.getId(), CostLifecycleStatus.DRAFT,
                CostLifecycleStatus.SUBMITTED, actor, null);
        CostRateResponse res = toResponse(r, workstationCode(r.getWorkstationId()));
        audit.record("COST_RATE_SUBMITTED", "cost_rate", r.getId(), r.getFactoryId(), null, res);
        events.publishEvent(new ApprovalRequestedEvent("COST_RATE", r.getId(),
                r.getRateType() + " @ " + r.getEffectiveFrom(), r.getFactoryId(), "COST_STD_APPROVE", actor));
        return res;
    }

    CostRateResponse approve(UUID id) {
        CostRate r = find(id);
        support.requireFactory("COST_STD_APPROVE", r.getFactoryId());
        CostValidation.requireStatus(r.getStatus(), CostLifecycleStatus.SUBMITTED, "approve rate");
        UUID actor = support.currentActor();
        CostValidation.requireDifferentActors(r.getPreparedBy(), actor, "approve");

        String expectedHash = CostValidation.hashCostRate(r.getFactoryId(), r.getLegalEntityId(), r.getRateType(),
                r.getWorkstationId(), r.getRatePerHour(), r.getCurrency(), r.getEffectiveFrom());
        if (!expectedHash.equals(r.getContentHash())) {
            throw new BusinessRuleException("Content hash mismatch on rate " + r.getId());
        }

        LocalDate today = LocalDate.now(clock);
        boolean activateNow = !r.getEffectiveFrom().isAfter(today);
        if (activateNow) {
            supersedeCurrentEffective(r, actor);
        }
        CostLifecycleStatus target = activateNow ? CostLifecycleStatus.EFFECTIVE : CostLifecycleStatus.APPROVED;
        r.setApprovedBy(actor);
        r.setApprovedAt(clock.instant());
        r.setStatus(target);
        r = rates.saveAndFlush(r);

        if (activateNow) {
            support.recordLifecycle(CostLifecycleEntityType.COST_RATE, r.getId(), CostLifecycleStatus.SUBMITTED,
                    CostLifecycleStatus.APPROVED, actor, null);
            support.recordLifecycle(CostLifecycleEntityType.COST_RATE, r.getId(), CostLifecycleStatus.APPROVED,
                    CostLifecycleStatus.EFFECTIVE, actor, "Effective immediately on approval");
        } else {
            support.recordLifecycle(CostLifecycleEntityType.COST_RATE, r.getId(), CostLifecycleStatus.SUBMITTED,
                    CostLifecycleStatus.APPROVED, actor, null);
        }
        CostRateResponse res = toResponse(r, workstationCode(r.getWorkstationId()));
        audit.record("COST_RATE_APPROVED", "cost_rate", r.getId(), r.getFactoryId(), null, res);
        return res;
    }

    CostRateResponse reject(UUID id, RejectRequest req) {
        CostRate r = find(id);
        support.requireFactory("COST_STD_APPROVE", r.getFactoryId());
        CostValidation.requireStatus(r.getStatus(), CostLifecycleStatus.SUBMITTED, "reject rate");
        UUID actor = support.currentActor();
        CostValidation.requireDifferentActors(r.getPreparedBy(), actor, "reject");

        r.setStatus(CostLifecycleStatus.DRAFT);
        r.setRejectionReason(req.reason().trim());
        r = rates.saveAndFlush(r);

        support.recordLifecycle(CostLifecycleEntityType.COST_RATE, r.getId(), CostLifecycleStatus.SUBMITTED,
                CostLifecycleStatus.DRAFT, actor, req.reason().trim());
        CostRateResponse res = toResponse(r, workstationCode(r.getWorkstationId()));
        audit.record("COST_RATE_REJECTED", "cost_rate", r.getId(), r.getFactoryId(), null, res);
        return res;
    }

    int activateDue(LocalDate today) {
        int activated = 0;
        for (CostRate r : rates.findDueForActivation(today)) {
            supersedeCurrentEffective(r, null);
            r.setStatus(CostLifecycleStatus.EFFECTIVE);
            rates.saveAndFlush(r);
            support.recordLifecycle(CostLifecycleEntityType.COST_RATE, r.getId(), CostLifecycleStatus.APPROVED,
                    CostLifecycleStatus.EFFECTIVE, null, "Scheduled activation");
            activated++;
        }
        return activated;
    }

    private void supersedeCurrentEffective(CostRate activating, UUID actor) {
        List<CostRate> prev = rates.findByFactoryIdAndRateTypeAndWorkstationIdAndStatusOrderByEffectiveFromDesc(
                activating.getFactoryId(), activating.getRateType(), activating.getWorkstationId(),
                CostLifecycleStatus.EFFECTIVE);
        for (CostRate old : prev) {
            if (!old.getId().equals(activating.getId()) && !old.getEffectiveFrom().isAfter(activating.getEffectiveFrom())) {
                old.setStatus(CostLifecycleStatus.SUPERSEDED);
                rates.saveAndFlush(old);
                support.recordLifecycle(CostLifecycleEntityType.COST_RATE, old.getId(), CostLifecycleStatus.EFFECTIVE,
                        CostLifecycleStatus.SUPERSEDED, actor, "Superseded by rate " + activating.getId());
            }
        }
    }

    private CostRate find(UUID id) {
        return rates.findById(id).orElseThrow(() -> new NotFoundException("Cost rate not found"));
    }

    private void validateWorkstation(UUID factoryId, UUID workstationId) {
        if (workstationId == null) {
            return;
        }
        WorkstationDirectory.WorkstationRef ws = workstations.findWorkstation(workstationId)
                .orElseThrow(() -> new NotFoundException("Workstation not found: " + workstationId));
        if (!ws.factoryId().equals(factoryId)) {
            throw new BusinessRuleException("Workstation belongs to another factory");
        }
    }

    private String workstationCode(UUID workstationId) {
        return workstationId == null ? null
                : workstations.findWorkstation(workstationId).map(WorkstationDirectory.WorkstationRef::code).orElse(null);
    }

    private CostRateResponse toResponse(CostRate r, String wsCode) {
        return new CostRateResponse(r.getId(), r.getFactoryId(), r.getLegalEntityId(), r.getRateType(),
                r.getWorkstationId(), wsCode, r.getRatePerHour(), r.getCurrency(), r.getEffectiveFrom(),
                r.getStatus(), r.getContentHash(), r.getPreparedBy(), r.getSubmittedAt(),
                r.getApprovedBy(), r.getApprovedAt(), r.getRejectionReason(), r.getVersion());
    }

    private static CostRateType parseType(String s) {
        try {
            return CostRateType.valueOf(s.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BusinessRuleException("Unknown rate type: " + s);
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
