package com.pms.inventory;

import java.time.Instant;
import java.util.UUID;

/** Lot reference of a posting: an existing lot by id, or a lot number to find-or-create. */
public record LotSpec(String lotNo, UUID lotId, Instant manufacturedAt, Instant expiresAt) {
}
