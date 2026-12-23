package com.sms.storefront;

import com.sms.common.web.NotFoundException;
import com.sms.customer.Customer;
import com.sms.sales.SalesOrder;
import com.sms.sales.SalesOrderRepository;
import com.sms.storefront.service.StorefrontAuthService;
import com.sms.storefront.service.StorefrontOrderAccess;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class StorefrontOrderAccessTest {
    private final StorefrontAuthService auth = mock(StorefrontAuthService.class);
    private final SalesOrderRepository orders = mock(SalesOrderRepository.class);
    private final StorefrontOrderAccess access = new StorefrontOrderAccess(auth, orders);
    private final Jwt jwt = mock(Jwt.class);
    private final UUID me = UUID.randomUUID();

    private SalesOrder orderOf(UUID customerId, String email) {
        Customer customer = new Customer();
        ReflectionTestUtils.setField(customer, "id", customerId);
        customer.setPrimaryEmail(email);
        SalesOrder order = new SalesOrder();
        order.setNumber("SO-1");
        order.setCustomer(customer);
        when(auth.requireIdentity(jwt))
                .thenReturn(new StorefrontAuthService.CustomerIdentity(UUID.randomUUID(), me, "me@example.com"));
        when(orders.findByNumber("SO-1")).thenReturn(Optional.of(order));
        return order;
    }

    @Test
    void ownerByCustomerRecordOrVerifiedEmailGetsOrder() {
        SalesOrder mine = orderOf(me, null);
        assertSame(mine, access.requireOwnedOrder(jwt, "SO-1"));
        SalesOrder byEmail = orderOf(UUID.randomUUID(), "ME@example.com");
        assertSame(byEmail, access.requireOwnedOrder(jwt, "SO-1"));
    }

    @Test
    void anotherCustomersOrderLooksMissing() {
        orderOf(UUID.randomUUID(), "other@example.com");
        assertThrows(NotFoundException.class, () -> access.requireOwnedOrder(jwt, "SO-1"));
    }
}
