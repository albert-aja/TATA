package com.pms.platform.events;

import java.util.UUID;

/** Emitted when a work order is placed on hold. */
public record WorkOrderHeldEvent(UUID woId, String woNo, UUID factoryId, String itemCode, String reason, UUID actorId) { }
