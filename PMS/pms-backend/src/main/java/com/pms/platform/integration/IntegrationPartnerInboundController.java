package com.pms.platform.integration;

import com.pms.platform.integration.CostIntegrationPort.CostDigestEntry;
import com.pms.platform.integration.CostIntegrationPort.CostSnapshotView;
import com.pms.platform.integration.IntegrationInboundService.AuthenticatedPartner;
import com.pms.platform.integration.ShipmentIntegrationPort.ShipmentSyncView;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Partner-facing integration API authenticated exclusively via HMAC-SHA256 headers (never staff JWTs). */
@RestController
@RequestMapping("/integration/v1")
class IntegrationPartnerInboundController {

    private final IntegrationInboundService service;

    IntegrationPartnerInboundController(IntegrationInboundService service) {
        this.service = service;
    }

    @PostMapping("/partners/handshake")
    HandshakeResponse handshake(
            @RequestHeader(value = HmacIntegrationAuth.HEADER_PARTNER, required = false) String partnerCode,
            @RequestHeader(value = HmacIntegrationAuth.HEADER_TIMESTAMP, required = false) String timestamp,
            @RequestHeader(value = HmacIntegrationAuth.HEADER_SIGNATURE, required = false) String signature,
            @RequestBody(required = false) byte[] rawBody) {
        AuthenticatedPartner partner = service.authenticate(partnerCode, timestamp, signature, rawBody);
        return service.handshake(partner);
    }

    @PostMapping("/events")
    InboundEventAck receiveEvent(
            @RequestHeader(value = HmacIntegrationAuth.HEADER_PARTNER, required = false) String partnerCode,
            @RequestHeader(value = HmacIntegrationAuth.HEADER_TIMESTAMP, required = false) String timestamp,
            @RequestHeader(value = HmacIntegrationAuth.HEADER_SIGNATURE, required = false) String signature,
            @RequestBody(required = false) byte[] rawBody) {
        AuthenticatedPartner partner = service.authenticate(partnerCode, timestamp, signature, rawBody);
        return service.receiveEvent(partner, rawBody);
    }

    @GetMapping("/shipments/{id}")
    ShipmentSyncView shipment(
            @RequestHeader(value = HmacIntegrationAuth.HEADER_PARTNER, required = false) String partnerCode,
            @RequestHeader(value = HmacIntegrationAuth.HEADER_TIMESTAMP, required = false) String timestamp,
            @RequestHeader(value = HmacIntegrationAuth.HEADER_SIGNATURE, required = false) String signature,
            @PathVariable UUID id) {
        service.authenticate(partnerCode, timestamp, signature, new byte[0]);
        return service.getShipment(id);
    }

    @GetMapping("/costs/digest")
    List<CostDigestEntry> costDigest(
            @RequestHeader(value = HmacIntegrationAuth.HEADER_PARTNER, required = false) String partnerCode,
            @RequestHeader(value = HmacIntegrationAuth.HEADER_TIMESTAMP, required = false) String timestamp,
            @RequestHeader(value = HmacIntegrationAuth.HEADER_SIGNATURE, required = false) String signature,
            @RequestParam(required = false) String factoryRef,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from) {
        service.authenticate(partnerCode, timestamp, signature, new byte[0]);
        return service.costDigest(factoryRef, from);
    }

    @GetMapping("/costs/{costRef}")
    CostSnapshotView costVersion(
            @RequestHeader(value = HmacIntegrationAuth.HEADER_PARTNER, required = false) String partnerCode,
            @RequestHeader(value = HmacIntegrationAuth.HEADER_TIMESTAMP, required = false) String timestamp,
            @RequestHeader(value = HmacIntegrationAuth.HEADER_SIGNATURE, required = false) String signature,
            @PathVariable UUID costRef,
            @RequestParam(required = false) Integer version) {
        service.authenticate(partnerCode, timestamp, signature, new byte[0]);
        return service.getCost(costRef, version);
    }
}
