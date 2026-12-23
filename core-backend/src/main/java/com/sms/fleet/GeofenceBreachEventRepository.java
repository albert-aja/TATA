package com.sms.fleet;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface GeofenceBreachEventRepository extends JpaRepository<GeofenceBreachEvent, UUID> {
    List<GeofenceBreachEvent> findTop50ByOrderByOccurredAtDesc();
}
