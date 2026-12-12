package com.pms.notification;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class NotificationUnitTest {

    @Test
    void enforcesRecipientOwnershipOrgWideAndFactoryVisibility() {
        UUID me = UUID.randomUUID(), other = UUID.randomUUID();
        UUID fa = UUID.randomUUID(), fb = UUID.randomUUID();

        assertThat(NotificationService.isVisibleToCaller(me, fa, me, Set.of(fa), false)).isTrue();
        assertThat(NotificationService.isVisibleToCaller(other, fa, me, Set.of(fa), false)).isFalse();
        assertThat(NotificationService.isVisibleToCaller(me, fb, me, Set.of(fa), false)).isFalse();
        assertThat(NotificationService.isVisibleToCaller(me, null, me, Set.of(fa), false)).isFalse();
        assertThat(NotificationService.isVisibleToCaller(me, null, me, Set.of(), true)).isTrue();
    }
}
