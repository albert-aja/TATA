package com.pms.wo;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class StationServiceUnitTest {

    @Test
    void picksInProgressBeforeReleasedOrOnHoldWorkOrder() {
        StationWorkOrder released = new StationWorkOrder(UUID.randomUUID(), "WO-1", UUID.randomUUID(), "FG-1", "Widget",
                BigDecimal.TEN, BigDecimal.ZERO, BigDecimal.ZERO, "PCS", "RELEASED", 1, null, 10, "Op");
        StationWorkOrder inProgress = new StationWorkOrder(UUID.randomUUID(), "WO-2", UUID.randomUUID(), "FG-2", "Gear",
                BigDecimal.TEN, BigDecimal.valueOf(3), BigDecimal.ZERO, "PCS", "IN_PROGRESS", 5, null, 10, "Op");
        StationWorkOrder onHold = new StationWorkOrder(UUID.randomUUID(), "WO-3", UUID.randomUUID(), "FG-3", "Pin",
                BigDecimal.TEN, BigDecimal.ZERO, BigDecimal.ZERO, "PCS", "ON_HOLD", 2, null, 10, "Op");

        assertThat(StationService.rankStatus(inProgress.status())).isLessThan(StationService.rankStatus(released.status()));
        assertThat(StationService.rankStatus(released.status())).isLessThan(StationService.rankStatus(onHold.status()));
        assertThat(List.of(onHold, released, inProgress).stream()
                .min((a, b) -> Integer.compare(StationService.rankStatus(a.status()), StationService.rankStatus(b.status())))
                .map(StationWorkOrder::no)).contains("WO-2");
    }
}
