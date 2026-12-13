package com.pms.inventory;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** The inventory module's public lot lookup for production and quality modules. They never touch inv tables. */
public interface LotQuery {

    record LotInfo(UUID id, UUID itemId, String lotNo, Instant expiresAt, String status) {
        public LotInfo(UUID id, UUID itemId, String lotNo, Instant expiresAt) {
            this(id, itemId, lotNo, expiresAt, "AVAILABLE");
        }
    }

    Optional<LotInfo> find(UUID lotId);
}
