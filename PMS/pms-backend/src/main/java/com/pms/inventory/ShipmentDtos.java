package com.pms.inventory;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

record ShipToPartyRequest(
        @NotBlank String type,
        @NotBlank @Size(max = 40) @Pattern(regexp = "[A-Za-z0-9][A-Za-z0-9._-]*") String code,
        @NotBlank @Size(max = 180) String name,
        @Size(max = 400) String address,
        @Size(max = 60) String legalEntityRef,
        @Size(max = 100) String externalRef,
        UUID integrationPartnerId) { }

record ShipToPartyActiveRequest(boolean active) { }

record ShipToPartyResponse(
        UUID id, ShipToPartyType type, String code, String name, String address,
        String legalEntityRef, String externalRef, UUID integrationPartnerId, boolean active) { }

record ShipmentLineInput(
        @NotNull UUID itemId,
        UUID binId,
        UUID lotId,
        String inventoryClass,
        @NotNull @DecimalMin("0.0001") BigDecimal qty,
        @NotBlank String uom,
        List<String> serials) { }

record ShipmentCreateRequest(
        @NotNull UUID warehouseId,
        @NotNull UUID shipToPartyId,
        String transferTypeOverride,
        @Size(max = 300) String transferTypeOverrideReason,
        @Size(max = 120) String carrierRef,
        @Size(max = 80) String vehicleRef,
        @Size(max = 500) String note,
        List<UUID> palletIds,
        @Valid List<ShipmentLineInput> lines) { }

record LoadShipmentRequest(
        @Size(max = 120) String carrierRef,
        @Size(max = 80) String vehicleRef) { }

record IntercompanyAckRequest(@Size(max = 300) String note) { }

record ReceiveLineInput(
        @NotNull UUID lineId,
        @NotNull @Positive BigDecimal receivedQtyBase,
        List<String> serials) { }

record ConfirmReceiptRequest(@jakarta.validation.constraints.NotEmpty @Valid List<ReceiveLineInput> lines) { }

record ShipmentPalletResponse(UUID id, UUID palletId, String palletCode, String palletStatus,
                              Instant loadedAt, UUID loadedBy) { }

record ShipmentLineResponse(UUID id, int lineNo, UUID shipmentPalletId, UUID itemId, String itemCode,
                            String itemName, UUID binId, UUID lotId, String lotNo, Instant manufacturedAt,
                            Instant expiresAt, String inventoryClass, BigDecimal qty, String uom,
                            BigDecimal qtyBase, String baseUom, BigDecimal receivedQtyBase,
                            List<String> serials) { }

record ShipmentSummaryResponse(UUID id, String no, UUID factoryId, UUID warehouseId, UUID shipToPartyId,
                               String shipToCode, String shipToName, ShipToPartyType shipToType,
                               TransferType transferType, String fromLegalEntityRef, String toLegalEntityRef,
                               ShipmentStatus status, String carrierRef, String vehicleRef,
                               Instant dispatchedAt, Instant intercompanyAckAt, Instant closedAt,
                               boolean duplicate) { }

record ShipmentDetailResponse(UUID id, String no, UUID factoryId, UUID warehouseId, UUID shipToPartyId,
                              String shipToCode, String shipToName, ShipToPartyType shipToType,
                              TransferType transferType, UUID transferTypeOverriddenBy,
                              String transferTypeOverrideReason, UUID fromLegalEntityId,
                              String fromLegalEntityRef, String toLegalEntityRef, ShipmentStatus status,
                              String carrierRef, String vehicleRef, String note, UUID correlationId,
                              Instant dispatchedAt, UUID dispatchedBy, UUID intercompanyAckBy,
                              Instant intercompanyAckAt, String intercompanyAckNote,
                              Instant closedAt, UUID closedBy, boolean duplicate,
                              List<ShipmentPalletResponse> pallets,
                              List<ShipmentLineResponse> lines) { }
