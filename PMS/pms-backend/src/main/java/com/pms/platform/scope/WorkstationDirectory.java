package com.pms.platform.scope;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Workstation facts other modules need (routing assignment) without touching org tables. */
public interface WorkstationDirectory {

    record WorkstationRef(UUID id, UUID factoryId, String code, String name, String type, boolean active) { }

    Optional<WorkstationRef> findWorkstation(UUID workstationId);

    List<WorkstationRef> workstationsOfFactory(UUID factoryId);
}
