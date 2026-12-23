package com.sms.fleet;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TelematicsTelemetryLogRepository extends JpaRepository<TelematicsTelemetryLog, UUID> {
    List<TelematicsTelemetryLog> findTop20ByVehicleIdOrderByRecordedAtDesc(UUID vehicleId);
}
