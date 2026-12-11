package com.pms.platform.scope;

import java.util.Optional;
import java.util.UUID;

/** Lets other modules verify that a scope target exists without touching org tables. */
public interface LocationDirectory {
    boolean exists(String scopeType, UUID scopeId);

    /** Display name of a scope target (ORG has none). */
    Optional<String> name(String scopeType, UUID scopeId);

    /** The warehouse a bin belongs to. */
    Optional<UUID> warehouseOfBin(UUID binId);
}
