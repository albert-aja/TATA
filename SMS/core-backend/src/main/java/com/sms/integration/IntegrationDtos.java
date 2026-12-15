package com.sms.integration;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Request and response contracts for SMS ⇄ PMS integration admin and inbound receiving flows. */
public final class IntegrationDtos {

    private IntegrationDtos() { }

    public record HandshakeResponse(
            String partnerCode,
            String system,
            List<String> supportedVersions,
            List<String> acceptedEvents,
            Instant serverTime) { }

    public record InboundEventAck(
            UUID eventId,
            boolean duplicate,
            String eventType,
            String status,
            UUID inboundShipmentId,
            String shipmentStatus) { }

    public record PartnerResponse(
            UUID id,
            String code,
            String name,
            String partnerType,
            String baseUrl,
            String secretRef,
            boolean enabled,
            Instant updatedAt) { }

    public record UpsertPartnerRequest(
            @NotBlank @Size(max = 40) String code,
            @NotBlank @Size(max = 150) String name,
            @Size(max = 30) String partnerType,
            @Size(max = 300) String baseUrl,
            @NotBlank @Size(max = 100) String secretRef,
            Boolean enabled) { }

    public record OutboxEventResponse(
            UUID id,
            UUID eventId,
            String partnerCode,
            String eventType,
            int eventVersion,
            String aggregateType,
            UUID aggregateId,
            String status,
            int attempts,
            Instant nextAttemptAt,
            String lastError,
            Instant sentAt,
            Instant createdAt) { }

    public record ProductLinkResponse(
            UUID id,
            String status,
            LocalDate validFrom,
            LocalDate validTo,
            String producerSystem,
            String producerFactoryRef,
            String producerItemCode,
            String producerGtin,
            UUID productVariantId,
            String variantSku,
            String variantName,
            UUID storeId,
            String storeCode,
            int qtyNumerator,
            int qtyDenominator,
            boolean serialRequired,
            boolean lotRequired,
            int priority,
            Instant updatedAt) { }

    public record CreateProductLinkRequest(
            @Size(max = 40) String producerFactoryRef,
            @NotBlank @Size(max = 60) String producerItemCode,
            @Size(max = 20) String producerGtin,
            @NotNull UUID productVariantId,
            UUID storeId,
            @Min(1) Integer qtyNumerator,
            @Min(1) Integer qtyDenominator,
            Boolean serialRequired,
            Boolean lotRequired,
            Integer priority,
            LocalDate validFrom,
            LocalDate validTo) { }

    public record LocationLinkResponse(
            UUID id,
            String status,
            String producerSystem,
            String shipToCode,
            String factoryRef,
            UUID storeId,
            String storeCode,
            String storeName,
            Instant updatedAt) { }

    public record CreateLocationLinkRequest(
            @NotBlank @Size(max = 60) String shipToCode,
            @Size(max = 40) String factoryRef,
            @NotNull UUID storeId) { }

    public record InboundShipmentSummary(
            UUID id,
            UUID externalShipmentId,
            String externalShipmentNo,
            String partnerCode,
            String factoryRef,
            String shipToCode,
            String shipToName,
            UUID storeId,
            String storeCode,
            String storeName,
            String status,
            String discrepancyFlag,
            String transferType,
            String fromLegalEntityRef,
            String toLegalEntityRef,
            boolean intercompanyAcknowledged,
            Instant dispatchedAt,
            String externalReceiptNo,
            Instant receivedAt,
            int lineCount,
            int unmappedLineCount) { }

    public record InboundShipmentLineDetail(
            UUID id,
            UUID externalLineId,
            int lineNo,
            String pmsItemCode,
            String gtin,
            String lotNo,
            Instant manufacturedAt,
            Instant expiresAt,
            String palletCode,
            String baseUom,
            BigDecimal baseQty,
            BigDecimal unitsPerBaseUom,
            int qtyExpected,
            int qtyReceived,
            int qtyRejected,
            String varianceReason,
            UUID productVariantId,
            String variantSku,
            String variantName,
            UUID productLinkId,
            boolean serialRequired,
            String status,
            List<String> expectedSerials) { }

    public record InboundShipmentDetail(
            InboundShipmentSummary summary,
            String carrierRef,
            String vehicleRef,
            UUID correlationId,
            String notes,
            List<InboundShipmentLineDetail> lines) { }

    public record ReceiveInboundLineCommand(
            @NotNull UUID lineId,
            @Min(0) int qtyReceived,
            @Min(0) int qtyRejected,
            @Size(max = 60) String varianceReason,
            List<String> serialsReceived) { }

    public record ReceiveInboundShipmentRequest(
            Boolean intercompanyAcknowledged,
            @Size(max = 500) String notes,
            @NotEmpty List<@Valid ReceiveInboundLineCommand> lines) { }

    public record RejectInboundShipmentRequest(
            @NotBlank @Size(max = 120) String reason,
            @Size(max = 500) String notes) { }

    public record RemapResult(
            UUID inboundShipmentId,
            String discrepancyFlag,
            UUID resolvedStoreId,
            int mappedLines,
            int pendingMappingLines,
            int pendingSerialLines) { }

    public record IntegrationHealthResponse(
            boolean integrationEnabled,
            long pendingOutbox,
            long failedOutbox,
            long deadOutbox,
            long sentOutbox,
            long openCostAlerts,
            String overallStatus) { }
}
