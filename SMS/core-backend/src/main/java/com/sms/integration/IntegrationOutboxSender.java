package com.sms.integration;

import java.util.UUID;

/** Transport abstraction for signed outbox delivery (mockable in tests without HTTP). */
public interface IntegrationOutboxSender {

    record OutboxMessage(
            UUID id,
            UUID eventId,
            String partnerCode,
            String eventType,
            int eventVersion,
            String aggregateType,
            UUID aggregateId,
            int aggregateVersion,
            UUID correlationId,
            String payloadJson) { }

    record SendResult(boolean success, Integer httpStatus, String errorMessage, long latencyMs) { }

    SendResult send(OutboxMessage message);
}
