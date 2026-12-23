package com.sms.storefront;

import com.sms.foundation.document.PrintableDocumentController;
import com.sms.storefront.controller.StorefrontNotificationController;
import com.sms.storefront.controller.StorefrontOrderController;
import com.sms.storefront.controller.StorefrontPickupController;
import com.sms.storefront.service.StorefrontCheckoutService;
import com.sms.storefront.service.StorefrontOrderAccess;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.RequestMapping;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class StaffEndpointAuthorizationTest {

    @Test
    void everyPrintEndpointDeclaresAPermission() {
        for (Method method : PrintableDocumentController.class.getDeclaredMethods()) {
            if (AnnotatedElementUtils.hasAnnotation(method, RequestMapping.class)) {
                assertNotNull(method.getAnnotation(PreAuthorize.class), method.getName());
            }
        }
    }

    @Test
    void storefrontStaffActionsDeclareAPermission() {
        assertGuarded(StorefrontPickupController.class, "stagePickup", "verifyHandover");
        assertGuarded(StorefrontNotificationController.class, "triggerMilestone");
    }

    private void assertGuarded(Class<?> type, String... names) {
        for (String name : names) {
            Method method = Arrays.stream(type.getDeclaredMethods())
                    .filter(m -> m.getName().equals(name)).findFirst().orElseThrow();
            assertNotNull(method.getAnnotation(PreAuthorize.class), name);
        }
    }

    @Test
    void simulatedPaymentIsOffByDefault() {
        StorefrontCheckoutService checkout = mock(StorefrontCheckoutService.class);
        StorefrontOrderController controller =
                new StorefrontOrderController(checkout, mock(StorefrontOrderAccess.class));
        assertThrows(com.sms.common.web.NotFoundException.class,
                () -> controller.simulatePayment(UUID.randomUUID(), mock(Jwt.class)));
        verifyNoInteractions(checkout);
    }
}
