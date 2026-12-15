package com.sms.integration;

import com.sms.common.security.SmsUserPrincipal;
import com.sms.integration.IntegrationDtos.CreateLocationLinkRequest;
import com.sms.integration.IntegrationDtos.CreateProductLinkRequest;
import com.sms.integration.IntegrationDtos.InboundShipmentDetail;
import com.sms.integration.IntegrationDtos.InboundShipmentSummary;
import com.sms.integration.IntegrationDtos.IntegrationHealthResponse;
import com.sms.integration.IntegrationDtos.LocationLinkResponse;
import com.sms.integration.IntegrationDtos.OutboxEventResponse;
import com.sms.integration.IntegrationDtos.PartnerResponse;
import com.sms.integration.IntegrationDtos.ProductLinkResponse;
import com.sms.integration.IntegrationDtos.ReceiveInboundShipmentRequest;
import com.sms.integration.IntegrationDtos.RejectInboundShipmentRequest;
import com.sms.integration.IntegrationDtos.RemapResult;
import com.sms.integration.IntegrationDtos.UpsertPartnerRequest;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Staff-facing API for PMS integration config, mapping, outbox replay, and inbound receipt. */
@RestController
@RequestMapping("/api/v1/pms-integration")
@RequiredArgsConstructor
public class IntegrationAdminController {

    private final IntegrationAdminService adminService;
    private final IntegrationOutboxService outboxService;
    private final InboundShipmentReceiptService inboundService;

    @GetMapping("/partners")
    @PreAuthorize("hasAuthority('PMS_INTEGRATION_VIEW')")
    public List<PartnerResponse> listPartners() {
        return adminService.listPartners();
    }

    @PostMapping("/partners")
    @PreAuthorize("hasAuthority('PMS_INTEGRATION_MANAGE')")
    public PartnerResponse upsertPartner(@Valid @RequestBody UpsertPartnerRequest request) {
        return adminService.upsertPartner(request);
    }

    @PutMapping("/partners/{id}/enabled")
    @PreAuthorize("hasAuthority('PMS_INTEGRATION_MANAGE')")
    public PartnerResponse setPartnerEnabled(@PathVariable UUID id, @RequestParam boolean enabled) {
        return adminService.setPartnerEnabled(id, enabled);
    }

    @GetMapping("/health")
    @PreAuthorize("hasAuthority('PMS_INTEGRATION_VIEW')")
    public IntegrationHealthResponse health() {
        return outboxService.getHealthSummary();
    }

    @GetMapping("/outbox")
    @PreAuthorize("hasAuthority('PMS_INTEGRATION_VIEW')")
    public List<OutboxEventResponse> listOutbox(@RequestParam(required = false) String status,
                                                @RequestParam(defaultValue = "50") int limit) {
        return outboxService.listEvents(status, limit);
    }

    @PostMapping("/outbox/{id}/replay")
    @PreAuthorize("hasAuthority('PMS_INTEGRATION_MANAGE')")
    public OutboxEventResponse replayOutbox(@PathVariable UUID id) {
        return outboxService.replay(id);
    }

    @GetMapping("/product-links")
    @PreAuthorize("hasAuthority('PMS_INTEGRATION_VIEW')")
    public List<ProductLinkResponse> listProductLinks() {
        return adminService.listProductLinks();
    }

    @PostMapping("/product-links")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('PMS_INTEGRATION_MANAGE')")
    public ProductLinkResponse createProductLink(@Valid @RequestBody CreateProductLinkRequest request) {
        return adminService.createProductLink(request);
    }

    @PutMapping("/product-links/{id}/active")
    @PreAuthorize("hasAuthority('PMS_INTEGRATION_MANAGE')")
    public void toggleProductLink(@PathVariable UUID id, @RequestParam boolean active) {
        adminService.toggleProductLink(id, active);
    }

    @GetMapping("/location-links")
    @PreAuthorize("hasAuthority('PMS_INTEGRATION_VIEW')")
    public List<LocationLinkResponse> listLocationLinks() {
        return adminService.listLocationLinks();
    }

    @PostMapping("/location-links")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('PMS_INTEGRATION_MANAGE')")
    public LocationLinkResponse createLocationLink(@Valid @RequestBody CreateLocationLinkRequest request) {
        return adminService.createLocationLink(request);
    }

    @PutMapping("/location-links/{id}/active")
    @PreAuthorize("hasAuthority('PMS_INTEGRATION_MANAGE')")
    public void toggleLocationLink(@PathVariable UUID id, @RequestParam boolean active) {
        adminService.toggleLocationLink(id, active);
    }

    @GetMapping("/inbound-shipments")
    @PreAuthorize("hasAnyAuthority('INBOUND_RECEIPT_MANAGE', 'INVENTORY_MANAGE', 'PMS_INTEGRATION_VIEW')")
    public List<InboundShipmentSummary> listInboundShipments(@RequestParam(required = false) UUID storeId,
                                                             @RequestParam(required = false) String status) {
        return inboundService.listShipments(storeId, status);
    }

    @GetMapping("/inbound-shipments/{id}")
    @PreAuthorize("hasAnyAuthority('INBOUND_RECEIPT_MANAGE', 'INVENTORY_MANAGE', 'PMS_INTEGRATION_VIEW')")
    public InboundShipmentDetail getInboundShipment(@PathVariable UUID id) {
        return inboundService.getShipmentDetail(id);
    }

    @PostMapping("/inbound-shipments/{id}/remap")
    @PreAuthorize("hasAnyAuthority('INBOUND_RECEIPT_MANAGE', 'PMS_INTEGRATION_MANAGE')")
    public RemapResult remapInboundShipment(@PathVariable UUID id) {
        return inboundService.remapShipment(id);
    }

    @PostMapping("/inbound-shipments/{id}/receive")
    @PreAuthorize("hasAnyAuthority('INBOUND_RECEIPT_MANAGE', 'INVENTORY_MANAGE')")
    public InboundShipmentDetail receiveInboundShipment(@PathVariable UUID id,
                                                        @Valid @RequestBody ReceiveInboundShipmentRequest request,
                                                        @AuthenticationPrincipal SmsUserPrincipal principal) {
        UUID actor = principal != null ? principal.employeeId() : null;
        return inboundService.receiveShipment(id, request, actor);
    }

    @PostMapping("/inbound-shipments/{id}/reject")
    @PreAuthorize("hasAnyAuthority('INBOUND_RECEIPT_MANAGE', 'INVENTORY_MANAGE')")
    public InboundShipmentDetail rejectInboundShipment(@PathVariable UUID id,
                                                       @Valid @RequestBody RejectInboundShipmentRequest request,
                                                       @AuthenticationPrincipal SmsUserPrincipal principal) {
        UUID actor = principal != null ? principal.employeeId() : null;
        return inboundService.rejectShipment(id, request, actor);
    }
}
