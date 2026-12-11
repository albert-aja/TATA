package com.pms.platform.integration;

import java.util.UUID;

/** One integration event to publish. partnerId may be null (not deliverable until routed to a partner). */
public record OutboxMessage(UUID eventId, String eventType, int eventVersion, String aggregateType, UUID aggregateId,
                            long aggregateVersion, UUID correlationId, UUID partnerId, String payloadJson) {
}
