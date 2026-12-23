package com.sms.fleet;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface VehicleTelematicsDeviceRepository extends JpaRepository<VehicleTelematicsDevice, UUID> {
    Optional<VehicleTelematicsDevice> findByVehicleId(UUID vehicleId);
    Optional<VehicleTelematicsDevice> findByDeviceImei(String deviceImei);
}
