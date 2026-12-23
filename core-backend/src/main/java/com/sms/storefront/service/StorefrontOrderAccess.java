package com.sms.storefront.service;

import com.sms.common.web.NotFoundException;
import com.sms.sales.SalesOrder;
import com.sms.sales.SalesOrderRepository;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

/** Customer ownership check for storefront orders. A foreign order looks the same as a missing one. */
@Component
@RequiredArgsConstructor
public class StorefrontOrderAccess {

    private final StorefrontAuthService authService;
    private final SalesOrderRepository salesOrderRepository;

    public StorefrontAuthService.CustomerIdentity identity(Jwt jwt) {
        return authService.requireIdentity(jwt);
    }

    public SalesOrder requireOwnedOrder(Jwt jwt, String orderNumber) {
        return requireOwner(jwt, salesOrderRepository.findByNumber(orderNumber).orElse(null));
    }

    public SalesOrder requireOwnedOrder(Jwt jwt, UUID orderId) {
        return requireOwner(jwt, salesOrderRepository.findById(orderId).orElse(null));
    }

    private SalesOrder requireOwner(Jwt jwt, SalesOrder order) {
        StorefrontAuthService.CustomerIdentity identity = authService.requireIdentity(jwt);
        if (order == null || !identity.owns(order.getCustomer())) {
            throw new NotFoundException("Order not found");
        }
        return order;
    }
}
