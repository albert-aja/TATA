package com.sms.fleet;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CustomerEtaNotificationRepository extends JpaRepository<CustomerEtaNotification, UUID> {
    List<CustomerEtaNotification> findByVehicleIdAndStatusIn(UUID vehicleId, List<String> statuses);
    List<CustomerEtaNotification> findTop50ByOrderByCreatedAtDesc();
}
