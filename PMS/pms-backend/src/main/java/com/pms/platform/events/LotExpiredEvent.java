package com.pms.platform.events;

import java.time.Instant;
import java.util.UUID;

/** Emitted when the expiry job transitions an expired lot to EXPIRED status. */
public record LotExpiredEvent(UUID lotId, UUID factoryId, UUID itemId, String itemCode, String lotNo, Instant expiresAt) { }
