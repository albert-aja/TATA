package com.sms.fleet;

import com.sms.fleet.FleetIntelligenceDto.OptimizedRouteResultDto;
import com.sms.fleet.FleetIntelligenceDto.PredictiveMaintenanceScoreDto;
import com.sms.fleet.FleetIntelligenceDto.RouteOptimizationRequest;
import com.sms.fleet.FleetIntelligenceDto.RouteStopInput;
import com.sms.fleet.FleetIntelligenceDto.TelematicsIngestResultDto;
import com.sms.fleet.FleetIntelligenceDto.TelematicsPacketRequest;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FleetIntelligenceServiceTest {

    @Mock
    private VehicleRepository vehicleRepository;
    @Mock
    private VehicleTelematicsDeviceRepository telematicsDeviceRepository;
    @Mock
    private TelematicsTelemetryLogRepository telemetryLogRepository;
    @Mock
    private FleetGeofenceZoneRepository geofenceZoneRepository;
    @Mock
    private GeofenceBreachEventRepository geofenceBreachEventRepository;
    @Mock
    private CustomerEtaNotificationRepository etaNotificationRepository;
    @Mock
    private VehicleMaintenanceScheduleRepository maintenanceScheduleRepository;
    @Mock
    private VehicleFuelLogRepository fuelLogRepository;
    @Mock
    private VehicleIncidentReportRepository incidentReportRepository;

    @InjectMocks
    private FleetIntelligenceService intelligenceService;

    private Vehicle truck;
    private UUID truckId;

    @BeforeEach
    void setUp() {
        truckId = UUID.randomUUID();
        truck = new Vehicle();
        ReflectionTestUtils.setField(truck, "id", truckId);
        truck.setRegistrationNumber("B 9201 TTA");
        truck.setBrandModel("Mitsubishi Colt Diesel FE74");
        truck.setVehicleType(VehicleType.LIGHT_TRUCK_4W);
        truck.setStatus(VehicleStatus.IN_USE);
        truck.setOdometerKm(45000);
        truck.setLastServiceOdometerKm(40000);
        truck.setServiceIntervalKm(10000);
    }

    @Test
    @DisplayName("Telematics packet ingestion should update odometer, detect geofence speeding, and dispatch ETA alert")
    void testIngestTelematicsTriggersGeofenceAndEta() {
        VehicleTelematicsDevice device = new VehicleTelematicsDevice();
        ReflectionTestUtils.setField(device, "id", UUID.randomUUID());
        device.setVehicle(truck);
        device.setDeviceImei("352093089123456");
        device.setHardwareModel("Teltonika FMB920");

        FleetGeofenceZone zone = new FleetGeofenceZone();
        ReflectionTestUtils.setField(zone, "id", UUID.randomUUID());
        zone.setName("Showroom Pusat Jakarta");
        zone.setZoneType("SHOWROOM");
        zone.setCenterLat(-6.2000);
        zone.setCenterLng(106.8166);
        zone.setRadiusMeters(500.0);
        zone.setSpeedLimitKmh(40.0);
        zone.setActive(true);

        CustomerEtaNotification eta = new CustomerEtaNotification();
        ReflectionTestUtils.setField(eta, "id", UUID.randomUUID());
        eta.setVehicle(truck);
        eta.setDeliveryOrderNumber("DO-2026-881");
        eta.setCustomerName("Budi Santoso");
        eta.setCustomerPhone("+628123456789");
        eta.setDestinationLat(-6.2200); // ~2.2 km away -> ~3 min at 55 km/h -> triggers 15-min threshold!
        eta.setDestinationLng(106.8166);
        eta.setTriggerThresholdMin(15);
        eta.setStatus("SCHEDULED");
        eta.setChannel("WHATSAPP");

        when(telematicsDeviceRepository.findByDeviceImei("352093089123456")).thenReturn(Optional.of(device));
        when(telematicsDeviceRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(vehicleRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(telemetryLogRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(geofenceZoneRepository.findByActiveTrue()).thenReturn(List.of(zone));
        when(geofenceBreachEventRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(etaNotificationRepository.findByVehicleIdAndStatusIn(any(), any())).thenReturn(List.of(eta));
        when(etaNotificationRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        TelematicsIngestResultDto result = intelligenceService.ingestTelematicsPacket(
                new TelematicsPacketRequest(
                        "352093089123456",
                        -6.2005, 106.8166,
                        55.0, // exceeds 40 km/h zone limit
                        true, 2400, 88.0, 13.8, 65.0, 45250, null
                )
        );

        assertThat(truck.getOdometerKm()).isEqualTo(45250);
        assertThat(result.triggeredBreaches()).hasSize(1);
        assertThat(result.triggeredBreaches().get(0).eventType()).isEqualTo("SPEEDING_IN_ZONE");
        assertThat(result.updatedEtaNotifications()).hasSize(1);
        assertThat(result.updatedEtaNotifications().get(0).status()).isEqualTo("SENT");
        assertThat(result.updatedEtaNotifications().get(0).messagePreview()).contains("Budi Santoso");
    }

    @Test
    @DisplayName("ETA evaluation should transition notification to ARRIVED within 150m of customer destination")
    void testEtaTransitionsToArrived() {
        CustomerEtaNotification eta = new CustomerEtaNotification();
        ReflectionTestUtils.setField(eta, "id", UUID.randomUUID());
        eta.setVehicle(truck);
        eta.setDeliveryOrderNumber("DO-2026-992");
        eta.setCustomerName("Siti Rahma");
        eta.setCustomerPhone("+628199988877");
        eta.setDestinationLat(-6.2100);
        eta.setDestinationLng(106.8200);
        eta.setTriggerThresholdMin(15);
        eta.setStatus("SENT");

        when(etaNotificationRepository.findByVehicleIdAndStatusIn(any(), any())).thenReturn(List.of(eta));
        when(etaNotificationRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        var updates = intelligenceService.evaluateCustomerEtaForPosition(
                truck, -6.2102, 106.8200, 15.0, Instant.now()
        );

        assertThat(updates).hasSize(1);
        assertThat(updates.get(0).status()).isEqualTo("ARRIVED");
        assertThat(updates.get(0).estimatedMinutes()).isEqualTo(0);
        assertThat(updates.get(0).messagePreview()).contains("telah tiba");
    }

    @Test
    @DisplayName("Nearest-Neighbor + 2-Opt route optimizer should shorten zig-zag multi-stop delivery route")
    void testRouteOptimizationReducesDistance() {
        // Deliberately zig-zagged stops starting from depot (0, 0)
        List<RouteStopInput> zigZagStops = List.of(
                new RouteStopInput("S1", "Pelanggan Utara Jauh", -6.100, 106.800, 1),
                new RouteStopInput("S2", "Pelanggan Selatan", -6.250, 106.800, 1),
                new RouteStopInput("S3", "Pelanggan Utara Dekat", -6.120, 106.805, 1),
                new RouteStopInput("S4", "Pelanggan Tengah", -6.200, 106.802, 1)
        );

        OptimizedRouteResultDto result = intelligenceService.optimizeDeliveryRoute(
                new RouteOptimizationRequest(-6.260, 106.800, 30.0, 15, zigZagStops)
        );

        assertThat(result.algorithm()).isEqualTo("NEAREST_NEIGHBOR_2OPT");
        assertThat(result.stopCount()).isEqualTo(4);
        assertThat(result.optimizedDistanceKm()).isLessThan(result.baselineDistanceKm());
        assertThat(result.distanceSavedKm()).isGreaterThan(0.0);
        assertThat(result.estimatedFuelSavedLiters()).isGreaterThan(0.0);
        // Should visit nearest southern stop (S2) first, then S4, then S3, then S1
        assertThat(result.orderedStops().get(0).stopId()).isEqualTo("S2");
        assertThat(result.orderedStops().get(3).stopId()).isEqualTo("S1");
    }

    @Test
    @DisplayName("Predictive maintenance should classify overheating + DTC + overdue vehicle as CRITICAL")
    void testPredictiveMaintenanceCriticalScore() {
        truck.setOdometerKm(52500); // +2500 km overdue past 50000

        VehicleTelematicsDevice dev = new VehicleTelematicsDevice();
        dev.setVehicle(truck);
        dev.setCoolantTempC(104.5); // Overheating (-25)
        dev.setBatteryVoltage(11.3); // Weak battery (-18)
        dev.setActiveDtcCodes("P0217,P0562"); // Active OBD-II DTC (-22)

        VehicleFuelLog recentFuel = new VehicleFuelLog();
        recentFuel.setEfficiencyKmPerLiter(BigDecimal.valueOf(6.0));
        VehicleFuelLog prevFuel = new VehicleFuelLog();
        prevFuel.setEfficiencyKmPerLiter(BigDecimal.valueOf(9.0)); // >20% drop (-12)

        when(telematicsDeviceRepository.findByVehicleId(truckId)).thenReturn(Optional.of(dev));
        when(maintenanceScheduleRepository.findByVehicleIdOrderByScheduledDateDesc(truckId)).thenReturn(List.of());
        when(incidentReportRepository.findByVehicleIdOrderByIncidentDateDesc(truckId)).thenReturn(List.of());
        when(fuelLogRepository.findByVehicleIdOrderByLogDateDesc(truckId)).thenReturn(List.of(recentFuel, prevFuel));

        PredictiveMaintenanceScoreDto score = intelligenceService.scoreVehicleHealth(truck);

        assertThat(score.riskLevel()).isEqualTo("CRITICAL");
        assertThat(score.healthScore()).isLessThan(45);
        assertThat(score.predictedFailureWindowDays()).isEqualTo(3);
        assertThat(score.riskFactors()).hasSizeGreaterThanOrEqualTo(4);
    }

    @Test
    @DisplayName("Predictive maintenance should classify healthy fleet unit as LOW risk")
    void testPredictiveMaintenanceHealthyScore() {
        when(telematicsDeviceRepository.findByVehicleId(truckId)).thenReturn(Optional.empty());
        when(maintenanceScheduleRepository.findByVehicleIdOrderByScheduledDateDesc(truckId)).thenReturn(List.of());
        when(incidentReportRepository.findByVehicleIdOrderByIncidentDateDesc(truckId)).thenReturn(List.of());
        when(fuelLogRepository.findByVehicleIdOrderByLogDateDesc(truckId)).thenReturn(List.of());

        PredictiveMaintenanceScoreDto score = intelligenceService.scoreVehicleHealth(truck);

        assertThat(score.riskLevel()).isEqualTo("LOW");
        assertThat(score.healthScore()).isEqualTo(100);
        assertThat(score.predictedFailureWindowDays()).isEqualTo(60);
    }
}
