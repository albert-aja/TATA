package com.pms.platform.integration;

/** Transport used by the dispatcher. No implementation ships in Phase 1 (HTTP sender arrives with Phase 6). */
public interface OutboxSender {
    SendResult send(OutboxMessage message, String partnerCode);
}
