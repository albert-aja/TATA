package com.sms.fleet;

import com.sms.common.audit.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "telematics_telemetry_log")
@Getter
@Setter
@NoArgsConstructor
public class TelematicsTelemetryLog extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "device_id", nullable = false)
    private VehicleTelematicsDevice device;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "vehicle_id", nullable = false)
    private Vehicle vehicle;

    @Column(name = "latitude", nullable = false)
    private double latitude;

    @Column(name = "longitude", nullable = false)
    private double longitude;

    @Column(name = "speed_kmh", nullable = false)
    private double speedKmh;

    @Column(name = "ignition_on", nullable = false)
    private boolean ignitionOn;

    @Column(name = "engine_rpm")
    private Integer engineRpm;

    @Column(name = "coolant_temp_c")
    private Double coolantTempC;

    @Column(name = "battery_voltage")
    private Double batteryVoltage;

    @Column(name = "fuel_level_pct")
    private Double fuelLevelPct;

    @Column(name = "odometer_km")
    private Integer odometerKm;

    @Column(name = "dtc_fault_codes", length = 255)
    private String dtcFaultCodes;

    @Column(name = "recorded_at", nullable = false)
    private Instant recordedAt = Instant.now();
}
