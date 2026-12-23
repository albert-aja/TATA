package com.sms.fleet;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FleetGeofenceZoneRepository extends JpaRepository<FleetGeofenceZone, UUID> {
    List<FleetGeofenceZone> findByActiveTrue();
}
