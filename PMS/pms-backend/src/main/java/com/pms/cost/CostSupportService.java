package com.pms.cost;

import com.pms.platform.audit.AuditablePrincipal;
import com.pms.platform.scope.FactoryDirectory;
import com.pms.platform.scope.ScopeGuard;
import com.pms.platform.web.NotFoundException;
import java.time.Clock;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

/** Shared actor/scope resolution and append-only lifecycle history helpers for {@code com.pms.cost}. */
@Service
class CostSupportService {

    private final ScopeGuard scope;
    private final FactoryDirectory factories;
    private final CostLifecycleHistoryRepository histories;
    private final Clock clock;

    CostSupportService(ScopeGuard scope, FactoryDirectory factories,
                       CostLifecycleHistoryRepository histories, Clock clock) {
        this.scope = scope;
        this.factories = factories;
        this.histories = histories;
        this.clock = clock;
    }

    UUID currentActor() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getPrincipal() instanceof AuditablePrincipal p ? p.auditId() : null;
    }

    void requireFactory(String permission, UUID factoryId) {
        if (!scope.can(permission, factoryId)) {
            throw new AccessDeniedException("Missing permission " + permission + " for factory " + factoryId);
        }
    }

    Set<UUID> readableFactories(UUID requestedFactoryId) {
        if (requestedFactoryId != null) {
            requireFactory("COST_VIEW", requestedFactoryId);
            return Set.of(requestedFactoryId);
        }
        return scope.current().factoryIds("COST_VIEW");
    }

    FactoryDirectory.FactoryRef requireFactoryRef(UUID factoryId) {
        return factories.find(factoryId)
                .orElseThrow(() -> new NotFoundException("Factory not found: " + factoryId));
    }

    void recordLifecycle(CostLifecycleEntityType type, UUID entityId,
                         CostLifecycleStatus from, CostLifecycleStatus to, UUID actor, String reason) {
        CostLifecycleHistory row = new CostLifecycleHistory();
        row.setEntityType(type);
        row.setEntityId(entityId);
        row.setFromStatus(from);
        row.setToStatus(to);
        row.setActor(actor);
        row.setAt(clock.instant());
        row.setReason(reason);
        histories.save(row);
    }

    List<LifecycleHistoryResponse> history(CostLifecycleEntityType type, UUID entityId) {
        return histories.findByEntityTypeAndEntityIdOrderByAtAsc(type, entityId).stream()
                .map(h -> new LifecycleHistoryResponse(h.getId(), h.getEntityType(), h.getEntityId(),
                        h.getFromStatus(), h.getToStatus(), h.getActor(), h.getAt(), h.getReason()))
                .toList();
    }
}
