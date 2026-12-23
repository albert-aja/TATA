package com.sms.storefront.controller;

import com.sms.storefront.dto.DeviceTokenRegisterRequest;
import com.sms.storefront.dto.StorefrontNotificationDto;
import com.sms.storefront.dto.TriggerMilestoneRequest;
import com.sms.storefront.service.StorefrontPushNotificationService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/storefront/notifications")
@RequiredArgsConstructor
public class StorefrontNotificationController {

    private final StorefrontPushNotificationService pushNotificationService;
    private final com.sms.storefront.service.StorefrontOrderAccess orderAccess;

    @PostMapping("/device-token")
    public ResponseEntity<Map<String, Object>> registerDeviceToken(@RequestBody DeviceTokenRegisterRequest req,
                                                                   @AuthenticationPrincipal Jwt jwt) {
        pushNotificationService.registerDeviceToken(new DeviceTokenRegisterRequest(
                customerId(jwt), req.deviceToken(), req.platform(), req.deviceModel()));
        return ResponseEntity.ok(Map.of("status", "SUCCESS", "message", "Device token registered successfully"));
    }

    @GetMapping
    public ResponseEntity<List<StorefrontNotificationDto>> getNotifications(
            @RequestParam(required = false) String orderNumber, @AuthenticationPrincipal Jwt jwt) {
        if (orderNumber != null && !orderNumber.isBlank()) {
            orderAccess.requireOwnedOrder(jwt, orderNumber);
            return ResponseEntity.ok(pushNotificationService.getOrderNotifications(orderNumber));
        }
        return ResponseEntity.ok(pushNotificationService.getCustomerNotifications(customerId(jwt)));
    }

    @GetMapping("/unread-count")
    public ResponseEntity<Map<String, Object>> getUnreadCount(@AuthenticationPrincipal Jwt jwt) {
        String customerId = customerId(jwt);
        long count = pushNotificationService.getUnreadCount(customerId);
        return ResponseEntity.ok(Map.of("customerId", customerId, "unreadCount", count));
    }

    @PutMapping("/{id}/read")
    public ResponseEntity<Map<String, Object>> markAsRead(@PathVariable String id, @AuthenticationPrincipal Jwt jwt) {
        pushNotificationService.markAsRead(id, customerId(jwt));
        return ResponseEntity.ok(Map.of("status", "SUCCESS", "notificationId", id));
    }

    private String customerId(Jwt jwt) {
        return String.valueOf(orderAccess.identity(jwt).accountId());
    }

    @PostMapping("/trigger-milestone")
    @PreAuthorize("hasAnyRole('OWNER','ADMIN') or hasAnyAuthority('DELIVERY_MANAGE','DELIVERY_PACK')")
    public ResponseEntity<StorefrontNotificationDto> triggerMilestone(@RequestBody TriggerMilestoneRequest req) {
        StorefrontNotificationDto dto = pushNotificationService.sendMilestoneNotification(
                req.orderNumber(),
                req.milestoneType(),
                req.customTitle(),
                req.customBody(),
                req.metadata()
        );
        return ResponseEntity.ok(dto);
    }
}

