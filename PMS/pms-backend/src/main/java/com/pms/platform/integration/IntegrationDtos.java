package com.pms.platform.integration;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** DTOs for integration partner management, outbox inspection/replay, reconciliation, and partner webhooks. */
record PartnerRequest(
        @NotBlank @Size(max = 40) String code,
        @NotBlank @Size(max = 30) String type,
        @Size(max = 300) String baseUrl,
        boolean enabled,
        @Size(max = 30) String authMode,
        @Size(max = 100) String secretRef,
        @Size(max = 100) String supportedVersions,
        Long version) { }

record PartnerResponse(
        UUID id,
        String code,
        String type,
        String baseUrl,
        boolean enabled,
        String authMode,
        String secretRef,
        String supportedVersions,
        boolean secretConfigured,
        long version,
        Instant createdAt) { }

record OutboxEventSummary(
        UUID id,
        UUID eventId,
        String eventType,
        int eventVersion,
        String aggregateType,
        UUID aggregateId,
        long aggregateVersion,
        UUID partnerId,
        String partnerCode,
        String status,
        int attempts,
        Instant nextAttemptAt,
        String lastError,
        Instant createdAt,
        Instant sentAt) { }

record ReconciliationResponse(
        UUID id,
        UUID shipmentId,
        String shipmentNo,
        UUID partnerId,
        String partnerCode,
        UUID externalReceiptId,
        String externalReceiptNo,
        String status,
        String varianceSummaryJson,
        String resolutionNote,
        UUID resolvedBy,
        Instant resolvedAt,
        UUID lastEventId,
        Instant updatedAt) { }

record ResolveReconciliationRequest(@NotBlank @Size(max = 500) String resolutionNote) { }

record HandshakeResponse(
        String partnerCode,
        String system,
        List<String> supportedVersions,
        List<String> supportedInboundEvents,
        Instant serverTime) { }

record InboundEventAck(
        UUID eventId,
        boolean duplicate,
        String eventType,
        String status,
        String reconciliationStatus) { }
