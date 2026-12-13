package com.pms.inventory;

import java.time.Instant;
import java.util.UUID;

/** Lot reference of a posting: an existing lot by id, or a lot number to find-or-create (optionally starting in QUARANTINE). */
public record LotSpec(String lotNo, UUID lotId, Instant manufacturedAt, Instant expiresAt, String initialStatus) {

    public LotSpec(String lotNo, UUID lotId, Instant manufacturedAt, Instant expiresAt) {
        this(lotNo, lotId, manufacturedAt, expiresAt, "AVAILABLE");
    }
}
