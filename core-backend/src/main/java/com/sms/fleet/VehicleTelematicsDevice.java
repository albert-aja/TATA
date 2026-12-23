package com.sms.fleet;

import com.sms.common.audit.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "vehicle_telematics_device")
@Getter
@Setter
@NoArgsConstructor
public class VehicleTelematicsDevice extends BaseEntity {

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "vehicle_id", nullable = false, unique = true)
    private Vehicle vehicle;

    @Column(name = "device_imei", nullable = false, unique = true, length = 40)
    private String deviceImei;

    @Column(name = "hardware_model", nullable = false, length = 100)
    private String hardwareModel;

    @Column(name = "sim_iccid", length = 40)
    private String simIccid;

    @Column(name = "firmware_version", length = 40)
    private String firmwareVersion;

    @Column(name = "status", nullable = false, length = 30)
    private String status = "ACTIVE";

    @Column(name = "ignition_on", nullable = false)
    private boolean ignitionOn = false;

    @Column(name = "engine_rpm")
    private Integer engineRpm = 0;

    @Column(name = "coolant_temp_c")
    private Double coolantTempC;

    @Column(name = "battery_voltage")
    private Double batteryVoltage;

    @Column(name = "fuel_level_pct")
    private Double fuelLevelPct;

    @Column(name = "odometer_km")
    private Integer odometerKm = 0;

    @Column(name = "last_latitude")
    private Double lastLatitude;

    @Column(name = "last_longitude")
    private Double lastLongitude;

    @Column(name = "last_speed_kmh")
    private Double lastSpeedKmh = 0.0;

    @Column(name = "active_dtc_codes", length = 255)
    private String activeDtcCodes;

    @Column(name = "last_heartbeat_at")
    private Instant lastHeartbeatAt;
}
