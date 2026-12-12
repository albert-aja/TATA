package com.pms.platform.events;

import java.time.Instant;
import java.util.UUID;

/** Emitted when an available lot with remaining stock is within the configured expiry warning window. */
public record LotExpiringEvent(UUID lotId, UUID factoryId, UUID itemId, String itemCode, String lotNo, Instant expiresAt) { }
