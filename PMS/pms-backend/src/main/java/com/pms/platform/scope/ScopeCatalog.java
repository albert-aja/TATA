package com.pms.platform.scope;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Location facts needed to resolve grants; implemented by the module that owns locations (org). */
public interface ScopeCatalog {
    Set<UUID> allFactories();
    Set<UUID> factoriesOfLegalEntity(UUID legalEntityId);
    Optional<UUID> factoryOfWarehouse(UUID warehouseId);
}
