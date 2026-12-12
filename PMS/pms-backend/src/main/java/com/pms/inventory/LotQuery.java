package com.pms.inventory;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** The inventory module's public lot lookup for production modules (work orders). They never touch inv tables. */
public interface LotQuery {

    record LotInfo(UUID id, UUID itemId, String lotNo, Instant expiresAt) { }

    Optional<LotInfo> find(UUID lotId);
}
