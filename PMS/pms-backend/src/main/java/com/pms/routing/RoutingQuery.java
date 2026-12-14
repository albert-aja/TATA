package com.pms.routing;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** The routing module's public API for production modules (work orders). They never touch rtg tables. */
public interface RoutingQuery {

    /** One operation of the approved version with the workstation the given factory assigned to it (null when none). */
    record Operation(UUID operationId, int seq, String name, String workstationType, BigDecimal setupMin, BigDecimal runMinPerUnit, boolean qcRequired,
                     UUID workstationId) { }

    record ApprovedRouting(UUID routingId, UUID versionId, int versionNo, List<Operation> operations) { }

    /** The currently APPROVED routing version for an item, with the factory's workstation assignments. */
    Optional<ApprovedRouting> currentApproved(UUID itemId, UUID factoryId);

    /** Returns ideal_cycle_seconds keyed by routing_operation.id where configured. */
    Map<UUID, BigDecimal> idealCycleSecondsByOperationIds(Collection<UUID> routingOperationIds);
}
