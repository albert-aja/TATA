package com.sms.fleet;

import com.sms.common.audit.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "fleet_geofence_zone")
@Getter
@Setter
@NoArgsConstructor
public class FleetGeofenceZone extends BaseEntity {

    @Column(name = "name", nullable = false, length = 120)
    private String name;

    @Column(name = "zone_type", nullable = false, length = 40)
    private String zoneType = "DELIVERY_HUB";

    @Column(name = "center_lat", nullable = false)
    private double centerLat;

    @Column(name = "center_lng", nullable = false)
    private double centerLng;

    @Column(name = "radius_meters", nullable = false)
    private double radiusMeters = 500.0;

    @Column(name = "speed_limit_kmh")
    private Double speedLimitKmh;

    @Column(name = "active", nullable = false)
    private boolean active = true;

    @Column(name = "alert_on_enter", nullable = false)
    private boolean alertOnEnter = true;

    @Column(name = "alert_on_exit", nullable = false)
    private boolean alertOnExit = true;
}
