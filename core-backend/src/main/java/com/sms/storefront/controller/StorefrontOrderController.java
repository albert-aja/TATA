package com.sms.storefront.controller;

import com.sms.storefront.dto.StorefrontOrderDto;
import com.sms.storefront.service.StorefrontCheckoutService;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import com.sms.common.web.NotFoundException;
import com.sms.storefront.service.StorefrontOrderAccess;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/storefront/orders")
@RequiredArgsConstructor
public class StorefrontOrderController {

    private final StorefrontCheckoutService checkoutService;
    private final StorefrontOrderAccess orderAccess;

    /** Development only: lets the demo apps mark a deposit paid without a payment gateway. */
    @Value("${sms.storefront.simulated-payment-enabled:false}")
    private boolean simulatedPaymentEnabled;

    @GetMapping
    public List<StorefrontOrderDto> listOrders(@AuthenticationPrincipal Jwt jwt) {
        return checkoutService.listOrders(orderAccess.identity(jwt));
    }

    @GetMapping("/{id}")
    public StorefrontOrderDto getOrder(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        orderAccess.requireOwnedOrder(jwt, id);
        return checkoutService.getOrder(id);
    }

    @GetMapping("/number/{number}")
    public StorefrontOrderDto getOrderByNumber(@PathVariable String number, @AuthenticationPrincipal Jwt jwt) {
        orderAccess.requireOwnedOrder(jwt, number);
        return checkoutService.getOrderByNumber(number);
    }

    @PostMapping("/{id}/pay")
    public StorefrontOrderDto simulatePayment(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        if (!simulatedPaymentEnabled) {
            throw new NotFoundException("Online payment is not available");
        }
        orderAccess.requireOwnedOrder(jwt, id);
        return checkoutService.simulatePayment(id);
    }
}
