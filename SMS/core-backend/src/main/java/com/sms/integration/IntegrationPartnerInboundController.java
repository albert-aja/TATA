package com.sms.integration;

import com.sms.integration.IntegrationDtos.HandshakeResponse;
import com.sms.integration.IntegrationDtos.InboundEventAck;
import com.sms.integration.IntegrationPartnerInboundService.AuthenticatedPartner;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Partner-facing integration API authenticated exclusively via HMAC-SHA256 headers. */
@RestController
@RequestMapping("/integration/v1")
@RequiredArgsConstructor
public class IntegrationPartnerInboundController {

    private final IntegrationPartnerInboundService service;

    @PostMapping("/partners/handshake")
    public HandshakeResponse handshake(
            @RequestHeader(value = HmacIntegrationAuth.HEADER_PARTNER, required = false) String partnerCode,
            @RequestHeader(value = HmacIntegrationAuth.HEADER_TIMESTAMP, required = false) String timestamp,
            @RequestHeader(value = HmacIntegrationAuth.HEADER_SIGNATURE, required = false) String signature,
            @RequestBody(required = false) byte[] rawBody) {
        AuthenticatedPartner partner = service.authenticate(partnerCode, timestamp, signature, rawBody);
        return service.handshake(partner);
    }

    @PostMapping("/events")
    public InboundEventAck receiveEvent(
            @RequestHeader(value = HmacIntegrationAuth.HEADER_PARTNER, required = false) String partnerCode,
            @RequestHeader(value = HmacIntegrationAuth.HEADER_TIMESTAMP, required = false) String timestamp,
            @RequestHeader(value = HmacIntegrationAuth.HEADER_SIGNATURE, required = false) String signature,
            @RequestBody(required = false) byte[] rawBody) {
        AuthenticatedPartner partner = service.authenticate(partnerCode, timestamp, signature, rawBody);
        return service.receiveEvent(partner, rawBody);
    }
}
