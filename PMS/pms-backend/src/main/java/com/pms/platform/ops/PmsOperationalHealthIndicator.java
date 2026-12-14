package com.pms.platform.ops;

import com.pms.platform.ops.OpsHealthService.ProbeSnapshot;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;

/** Contributes PMS database + attachment storage readiness to /actuator/health. */
@Component("pmsOperational")
class PmsOperationalHealthIndicator implements HealthIndicator {

    private final OpsHealthService service;

    PmsOperationalHealthIndicator(OpsHealthService service) {
        this.service = service;
    }

    @Override
    public Health health() {
        ProbeSnapshot snap = service.probe();
        Health.Builder builder = (snap.databaseUp() && snap.storageWritable()) ? Health.up() : Health.down();
        return builder
                .withDetail("databaseUp", snap.databaseUp())
                .withDetail("storageWritable", snap.storageWritable())
                .withDetail("deadOutboxEvents", snap.deadOutbox())
                .withDetail("pendingOutboxEvents", snap.pendingOutbox())
                .build();
    }
}
