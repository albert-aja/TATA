package com.sms.fleet;

import com.sms.fleet.FleetIntelligenceDto.CreateGeofenceZoneRequest;
import com.sms.fleet.FleetIntelligenceDto.CustomerEtaNotificationDto;
import com.sms.fleet.FleetIntelligenceDto.GeofenceBreachEventDto;
import com.sms.fleet.FleetIntelligenceDto.GeofenceZoneDto;
import com.sms.fleet.FleetIntelligenceDto.OptimizedRouteResultDto;
import com.sms.fleet.FleetIntelligenceDto.OptimizedRouteStopDto;
import com.sms.fleet.FleetIntelligenceDto.PredictiveMaintenanceScoreDto;
import com.sms.fleet.FleetIntelligenceDto.RegisterTelematicsDeviceRequest;
import com.sms.fleet.FleetIntelligenceDto.RouteOptimizationRequest;
import com.sms.fleet.FleetIntelligenceDto.RouteStopInput;
import com.sms.fleet.FleetIntelligenceDto.ScheduleCustomerEtaRequest;
import com.sms.fleet.FleetIntelligenceDto.TelematicsDeviceDto;
import com.sms.fleet.FleetIntelligenceDto.TelematicsIngestResultDto;
import com.sms.fleet.FleetIntelligenceDto.TelematicsPacketRequest;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Fleet Intelligence & Telematics Service (Q.12).
 *
 * Implements:
 * 1. Dedicated in-vehicle telematics hardware provisioning & OBD-II/GPS packet ingestion.
 * 2. Automated customer arrival notifications (ETA) using live Haversine distance & speed.
 * 3. Dynamic circular geofencing & speeding/entry breach detection.
 * 4. Multi-stop delivery route optimization (Nearest-Neighbor + 2-Opt local search).
 * 5. Predictive fleet maintenance health scoring from odometer wear, OBD-II anomalies,
 *    overdue schedules, fuel degradation, and open incident history.
 */
@Service
@RequiredArgsConstructor
public class FleetIntelligenceService {

    private static final double EARTH_RADIUS_KM = 6371.0;
    private static final double DEFAULT_URBAN_SPEED_KMH = 30.0;
    private static final double ARRIVAL_RADIUS_KM = 0.15;
    private static final double FUEL_LITERS_PER_KM = 0.14;

    private final VehicleRepository vehicleRepository;
    private final VehicleTelematicsDeviceRepository telematicsDeviceRepository;
    private final TelematicsTelemetryLogRepository telemetryLogRepository;
    private final FleetGeofenceZoneRepository geofenceZoneRepository;
    private final GeofenceBreachEventRepository geofenceBreachEventRepository;
    private final CustomerEtaNotificationRepository etaNotificationRepository;
    private final VehicleMaintenanceScheduleRepository maintenanceScheduleRepository;
    private final VehicleFuelLogRepository fuelLogRepository;
    private final VehicleIncidentReportRepository incidentReportRepository;

    // =========================================================================
    // 1. DEDICATED IN-VEHICLE TELEMATICS HARDWARE
    // =========================================================================

    @Transactional(readOnly = true)
    public List<TelematicsDeviceDto> listTelematicsDevices() {
        return telematicsDeviceRepository.findAll().stream()
                .map(this::toDeviceDto)
                .toList();
    }

    @Transactional
    public TelematicsDeviceDto registerTelematicsDevice(RegisterTelematicsDeviceRequest req) {
        Vehicle vehicle = vehicleRepository.findById(req.vehicleId())
                .orElseThrow(() -> new IllegalArgumentException("Vehicle not found: " + req.vehicleId()));

        VehicleTelematicsDevice device = telematicsDeviceRepository.findByVehicleId(req.vehicleId())
                .orElseGet(VehicleTelematicsDevice::new);

        device.setVehicle(vehicle);
        device.setDeviceImei(req.deviceImei().trim());
        device.setHardwareModel(req.hardwareModel().trim());
        device.setSimIccid(req.simIccid());
        device.setFirmwareVersion(req.firmwareVersion() != null ? req.firmwareVersion() : "v1.0.0");
        device.setStatus("ACTIVE");
        device.setOdometerKm(vehicle.getOdometerKm() != null ? vehicle.getOdometerKm() : 0);
        device.setLastHeartbeatAt(Instant.now());

        return toDeviceDto(telematicsDeviceRepository.save(device));
    }

    @Transactional
    public TelematicsIngestResultDto ingestTelematicsPacket(TelematicsPacketRequest packet) {
        VehicleTelematicsDevice device = telematicsDeviceRepository.findByDeviceImei(packet.deviceImei().trim())
                .orElseThrow(() -> new IllegalArgumentException("Telematics device IMEI not registered: " + packet.deviceImei()));

        Vehicle vehicle = device.getVehicle();
        Instant now = Instant.now();

        device.setLastLatitude(packet.latitude());
        device.setLastLongitude(packet.longitude());
        device.setLastSpeedKmh(packet.speedKmh());
        device.setIgnitionOn(packet.ignitionOn());
        if (packet.engineRpm() != null) device.setEngineRpm(packet.engineRpm());
        if (packet.coolantTempC() != null) device.setCoolantTempC(packet.coolantTempC());
        if (packet.batteryVoltage() != null) device.setBatteryVoltage(packet.batteryVoltage());
        if (packet.fuelLevelPct() != null) device.setFuelLevelPct(packet.fuelLevelPct());
        if (packet.odometerKm() != null && packet.odometerKm() > 0) {
            device.setOdometerKm(packet.odometerKm());
            if (vehicle.getOdometerKm() == null || packet.odometerKm() > vehicle.getOdometerKm()) {
                vehicle.setOdometerKm(packet.odometerKm());
                vehicleRepository.save(vehicle);
            }
        }
        device.setActiveDtcCodes(packet.dtcFaultCodes());
        device.setLastHeartbeatAt(now);
        device.setStatus("ACTIVE");
        device = telematicsDeviceRepository.save(device);

        TelematicsTelemetryLog log = new TelematicsTelemetryLog();
        log.setDevice(device);
        log.setVehicle(vehicle);
        log.setLatitude(packet.latitude());
        log.setLongitude(packet.longitude());
        log.setSpeedKmh(packet.speedKmh());
        log.setIgnitionOn(packet.ignitionOn());
        log.setEngineRpm(packet.engineRpm());
        log.setCoolantTempC(packet.coolantTempC());
        log.setBatteryVoltage(packet.batteryVoltage());
        log.setFuelLevelPct(packet.fuelLevelPct());
        log.setOdometerKm(packet.odometerKm());
        log.setDtcFaultCodes(packet.dtcFaultCodes());
        log.setRecordedAt(now);
        telemetryLogRepository.save(log);

        List<GeofenceBreachEventDto> breaches = evaluateGeofencesForPosition(
                vehicle, packet.latitude(), packet.longitude(), packet.speedKmh(), now
        );
        List<CustomerEtaNotificationDto> etaUpdates = evaluateCustomerEtaForPosition(
                vehicle, packet.latitude(), packet.longitude(), packet.speedKmh(), now
        );

        return new TelematicsIngestResultDto(toDeviceDto(device), breaches, etaUpdates);
    }

    // =========================================================================
    // 2. AUTOMATED CUSTOMER ARRIVAL NOTIFICATIONS (ETA)
    // =========================================================================

    @Transactional(readOnly = true)
    public List<CustomerEtaNotificationDto> listEtaNotifications() {
        return etaNotificationRepository.findTop50ByOrderByCreatedAtDesc().stream()
                .map(this::toEtaDto)
                .toList();
    }

    @Transactional
    public CustomerEtaNotificationDto scheduleCustomerEta(ScheduleCustomerEtaRequest req) {
        Vehicle vehicle = vehicleRepository.findById(req.vehicleId())
                .orElseThrow(() -> new IllegalArgumentException("Vehicle not found: " + req.vehicleId()));

        CustomerEtaNotification eta = new CustomerEtaNotification();
        eta.setVehicle(vehicle);
        eta.setDeliveryOrderNumber(req.deliveryOrderNumber().trim());
        eta.setCustomerName(req.customerName().trim());
        eta.setCustomerPhone(req.customerPhone().trim());
        eta.setDestinationLat(req.destinationLat());
        eta.setDestinationLng(req.destinationLng());
        eta.setTriggerThresholdMin(req.triggerThresholdMin() != null && req.triggerThresholdMin() > 0
                ? req.triggerThresholdMin() : 15);
        eta.setChannel(req.channel() != null && !req.channel().isBlank() ? req.channel().toUpperCase() : "WHATSAPP");
        eta.setStatus("SCHEDULED");

        Optional<VehicleTelematicsDevice> devOpt = telematicsDeviceRepository.findByVehicleId(vehicle.getId());
        if (devOpt.isPresent() && devOpt.get().getLastLatitude() != null && devOpt.get().getLastLongitude() != null) {
            VehicleTelematicsDevice dev = devOpt.get();
            applyEtaComputation(eta, vehicle, dev.getLastLatitude(), dev.getLastLongitude(),
                    dev.getLastSpeedKmh() != null ? dev.getLastSpeedKmh() : DEFAULT_URBAN_SPEED_KMH, Instant.now());
        } else {
            eta.setMessagePreview(String.format(
                    "Halo %s, pengantaran %s oleh armada %s sedang dijadwalkan.",
                    eta.getCustomerName(), eta.getDeliveryOrderNumber(), vehicle.getRegistrationNumber()
            ));
        }

        return toEtaDto(etaNotificationRepository.save(eta));
    }

    public List<CustomerEtaNotificationDto> evaluateCustomerEtaForPosition(
            Vehicle vehicle, double lat, double lng, double speedKmh, Instant now
    ) {
        List<CustomerEtaNotification> pending = etaNotificationRepository.findByVehicleIdAndStatusIn(
                vehicle.getId(), List.of("SCHEDULED", "SENT")
        );
        List<CustomerEtaNotificationDto> updated = new ArrayList<>();
        for (CustomerEtaNotification eta : pending) {
            applyEtaComputation(eta, vehicle, lat, lng, speedKmh, now);
            updated.add(toEtaDto(etaNotificationRepository.save(eta)));
        }
        return updated;
    }

    private void applyEtaComputation(
            CustomerEtaNotification eta, Vehicle vehicle, double lat, double lng, double speedKmh, Instant now
    ) {
        double distanceKm = round2(haversineKm(lat, lng, eta.getDestinationLat(), eta.getDestinationLng()));
        double effectiveSpeed = (speedKmh >= 10.0 && speedKmh <= 90.0) ? speedKmh : DEFAULT_URBAN_SPEED_KMH;
        int estimatedMin = (int) Math.max(1, Math.round((distanceKm / effectiveSpeed) * 60.0));

        eta.setDistanceRemainingKm(distanceKm);
        eta.setEstimatedMinutes(distanceKm <= ARRIVAL_RADIUS_KM ? 0 : estimatedMin);
        eta.setEtaTimestamp(now.plus(eta.getEstimatedMinutes(), ChronoUnit.MINUTES));

        if (distanceKm <= ARRIVAL_RADIUS_KM) {
            eta.setStatus("ARRIVED");
            if (eta.getSentAt() == null) eta.setSentAt(now);
            eta.setMessagePreview(String.format(
                    "Halo %s, armada pengantaran SMS Mart (%s) untuk pesanan %s telah tiba di lokasi Anda.",
                    eta.getCustomerName(), vehicle.getRegistrationNumber(), eta.getDeliveryOrderNumber()
            ));
        } else if (estimatedMin <= eta.getTriggerThresholdMin()) {
            if ("SCHEDULED".equals(eta.getStatus())) {
                eta.setStatus("SENT");
                eta.setSentAt(now);
            }
            eta.setMessagePreview(String.format(
                    "Halo %s, armada pengantaran SMS Mart (%s) untuk pesanan %s diperkirakan tiba dalam ~%d menit (%.1f km lagi).",
                    eta.getCustomerName(), vehicle.getRegistrationNumber(), eta.getDeliveryOrderNumber(),
                    estimatedMin, distanceKm
            ));
        } else {
            eta.setMessagePreview(String.format(
                    "Dalam perjalanan (%s): ~%d menit lagi (%.1f km) menuju %s.",
                    vehicle.getRegistrationNumber(), estimatedMin, distanceKm, eta.getCustomerName()
            ));
        }
    }

    // =========================================================================
    // 3. DYNAMIC GEOFENCING
    // =========================================================================

    @Transactional(readOnly = true)
    public List<GeofenceZoneDto> listGeofenceZones() {
        return geofenceZoneRepository.findAll().stream().map(this::toGeofenceDto).toList();
    }

    @Transactional
    public GeofenceZoneDto createGeofenceZone(CreateGeofenceZoneRequest req) {
        FleetGeofenceZone zone = new FleetGeofenceZone();
        zone.setName(req.name().trim());
        zone.setZoneType(req.zoneType() != null && !req.zoneType().isBlank() ? req.zoneType().toUpperCase() : "DELIVERY_HUB");
        zone.setCenterLat(req.centerLat());
        zone.setCenterLng(req.centerLng());
        zone.setRadiusMeters(Math.max(50.0, req.radiusMeters()));
        zone.setSpeedLimitKmh(req.speedLimitKmh());
        zone.setActive(true);
        zone.setAlertOnEnter(req.alertOnEnter() == null || req.alertOnEnter());
        zone.setAlertOnExit(req.alertOnExit() == null || req.alertOnExit());
        return toGeofenceDto(geofenceZoneRepository.save(zone));
    }

    @Transactional
    public GeofenceZoneDto toggleGeofenceZone(UUID zoneId, boolean active) {
        FleetGeofenceZone zone = geofenceZoneRepository.findById(zoneId)
                .orElseThrow(() -> new IllegalArgumentException("Geofence zone not found: " + zoneId));
        zone.setActive(active);
        return toGeofenceDto(geofenceZoneRepository.save(zone));
    }

    @Transactional(readOnly = true)
    public List<GeofenceBreachEventDto> listGeofenceBreaches() {
        return geofenceBreachEventRepository.findTop50ByOrderByOccurredAtDesc().stream()
                .map(this::toBreachDto)
                .toList();
    }

    @Transactional
    public GeofenceBreachEventDto acknowledgeBreach(UUID breachId) {
        GeofenceBreachEvent breach = geofenceBreachEventRepository.findById(breachId)
                .orElseThrow(() -> new IllegalArgumentException("Geofence breach not found: " + breachId));
        breach.setAcknowledged(true);
        return toBreachDto(geofenceBreachEventRepository.save(breach));
    }

    public List<GeofenceBreachEventDto> evaluateGeofencesForPosition(
            Vehicle vehicle, double lat, double lng, double speedKmh, Instant now
    ) {
        List<FleetGeofenceZone> activeZones = geofenceZoneRepository.findByActiveTrue();
        List<GeofenceBreachEventDto> triggered = new ArrayList<>();

        for (FleetGeofenceZone zone : activeZones) {
            double distanceM = round1(haversineKm(lat, lng, zone.getCenterLat(), zone.getCenterLng()) * 1000.0);
            boolean inside = distanceM <= zone.getRadiusMeters();

            if (inside) {
                boolean speeding = zone.getSpeedLimitKmh() != null && speedKmh > zone.getSpeedLimitKmh();
                if (speeding || zone.isAlertOnEnter()) {
                    GeofenceBreachEvent ev = new GeofenceBreachEvent();
                    ev.setGeofence(zone);
                    ev.setVehicle(vehicle);
                    ev.setEventType(speeding ? "SPEEDING_IN_ZONE" : "ENTERED");
                    ev.setLatitude(lat);
                    ev.setLongitude(lng);
                    ev.setSpeedKmh(speedKmh);
                    ev.setDistanceFromCenterM(distanceM);
                    ev.setAcknowledged(false);
                    ev.setOccurredAt(now);
                    triggered.add(toBreachDto(geofenceBreachEventRepository.save(ev)));
                }
            }
        }
        return triggered;
    }

    // =========================================================================
    // 4. ROUTE OPTIMIZATION ALGORITHMS (NEAREST-NEIGHBOR + 2-OPT)
    // =========================================================================

    public OptimizedRouteResultDto optimizeDeliveryRoute(RouteOptimizationRequest request) {
        List<RouteStopInput> stops = request.stops() != null ? request.stops() : List.of();
        double avgSpeed = (request.averageSpeedKmh() != null && request.averageSpeedKmh() > 5.0)
                ? request.averageSpeedKmh() : DEFAULT_URBAN_SPEED_KMH;
        int serviceMin = (request.serviceMinutesPerStop() != null && request.serviceMinutesPerStop() >= 0)
                ? request.serviceMinutesPerStop() : 15;

        if (stops.isEmpty()) {
            return new OptimizedRouteResultDto("NEAREST_NEIGHBOR_2OPT", 0, 0, 0, 0, 0, 0, 0, List.of());
        }

        double baselineDistance = computeRouteDistance(request.depotLat(), request.depotLng(), stops);

        // Step A: Nearest-Neighbor Greedy Construction
        List<RouteStopInput> remaining = new ArrayList<>(stops);
        List<RouteStopInput> route = new ArrayList<>(stops.size());
        double curLat = request.depotLat();
        double curLng = request.depotLng();

        while (!remaining.isEmpty()) {
            int bestIdx = 0;
            double bestDist = Double.MAX_VALUE;
            for (int i = 0; i < remaining.size(); i++) {
                RouteStopInput cand = remaining.get(i);
                double d = haversineKm(curLat, curLng, cand.latitude(), cand.longitude());
                if (d < bestDist) {
                    bestDist = d;
                    bestIdx = i;
                }
            }
            RouteStopInput chosen = remaining.remove(bestIdx);
            route.add(chosen);
            curLat = chosen.latitude();
            curLng = chosen.longitude();
        }

        // Step B: 2-Opt Local Search Improvement
        boolean improved = true;
        int maxIterations = 50;
        int iter = 0;
        while (improved && route.size() >= 3 && iter < maxIterations) {
            improved = false;
            iter++;
            double currentBest = computeRouteDistance(request.depotLat(), request.depotLng(), route);
            for (int i = 0; i < route.size() - 1; i++) {
                for (int k = i + 1; k < route.size(); k++) {
                    List<RouteStopInput> candidate = twoOptSwap(route, i, k);
                    double candDist = computeRouteDistance(request.depotLat(), request.depotLng(), candidate);
                    if (candDist + 0.001 < currentBest) {
                        route = candidate;
                        currentBest = candDist;
                        improved = true;
                    }
                }
            }
        }

        // Build ordered stop timeline
        List<OptimizedRouteStopDto> ordered = new ArrayList<>(route.size());
        double prevLat = request.depotLat();
        double prevLng = request.depotLng();
        double cumulativeDist = 0.0;
        int cumulativeMin = 0;

        for (int i = 0; i < route.size(); i++) {
            RouteStopInput s = route.get(i);
            double legDist = haversineKm(prevLat, prevLng, s.latitude(), s.longitude());
            cumulativeDist += legDist;
            int travelMin = (int) Math.max(1, Math.round((legDist / avgSpeed) * 60.0));
            cumulativeMin += travelMin + (i > 0 ? serviceMin : 0);

            ordered.add(new OptimizedRouteStopDto(
                    i + 1,
                    s.stopId(),
                    s.label(),
                    s.latitude(),
                    s.longitude(),
                    round2(legDist),
                    round2(cumulativeDist),
                    cumulativeMin
            ));
            prevLat = s.latitude();
            prevLng = s.longitude();
        }

        double optimizedDist = round2(cumulativeDist);
        double baselineRounded = round2(baselineDistance);
        double savedKm = round2(Math.max(0.0, baselineRounded - optimizedDist));
        double savedPct = baselineRounded > 0 ? round1((savedKm / baselineRounded) * 100.0) : 0.0;
        double fuelSavedL = round2(savedKm * FUEL_LITERS_PER_KM);
        int totalMinutes = cumulativeMin + serviceMin;

        return new OptimizedRouteResultDto(
                "NEAREST_NEIGHBOR_2OPT",
                ordered.size(),
                baselineRounded,
                optimizedDist,
                savedKm,
                savedPct,
                fuelSavedL,
                totalMinutes,
                ordered
        );
    }

    private double computeRouteDistance(double depotLat, double depotLng, List<RouteStopInput> stops) {
        double total = 0.0;
        double lat = depotLat;
        double lng = depotLng;
        for (RouteStopInput stop : stops) {
            total += haversineKm(lat, lng, stop.latitude(), stop.longitude());
            lat = stop.latitude();
            lng = stop.longitude();
        }
        return total;
    }

    private List<RouteStopInput> twoOptSwap(List<RouteStopInput> route, int i, int k) {
        List<RouteStopInput> result = new ArrayList<>(route.size());
        for (int c = 0; c < i; c++) result.add(route.get(c));
        for (int c = k; c >= i; c--) result.add(route.get(c));
        for (int c = k + 1; c < route.size(); c++) result.add(route.get(c));
        return result;
    }

    // =========================================================================
    // 5. PREDICTIVE FLEET MAINTENANCE SCORING
    // =========================================================================

    @Transactional(readOnly = true)
    public List<PredictiveMaintenanceScoreDto> getPredictiveMaintenanceScores() {
        List<Vehicle> vehicles = vehicleRepository.findAll();
        List<PredictiveMaintenanceScoreDto> scores = new ArrayList<>(vehicles.size());

        for (Vehicle v : vehicles) {
            scores.add(scoreVehicleHealth(v));
        }

        scores.sort(Comparator.comparingInt(PredictiveMaintenanceScoreDto::healthScore));
        return scores;
    }

    public PredictiveMaintenanceScoreDto scoreVehicleHealth(Vehicle v) {
        int score = 100;
        List<String> factors = new ArrayList<>();

        int odo = v.getOdometerKm() != null ? v.getOdometerKm() : 0;
        int lastSvcOdo = v.getLastServiceOdometerKm() != null ? v.getLastServiceOdometerKm() : 0;
        int interval = (v.getServiceIntervalKm() != null && v.getServiceIntervalKm() > 0)
                ? v.getServiceIntervalKm() : 10000;
        double wearRatio = (double) Math.max(0, odo - lastSvcOdo) / interval;

        if (wearRatio >= 1.0) {
            score -= 28;
            factors.add(String.format("Melewati interval servis (+%d km)", (odo - lastSvcOdo) - interval));
        } else if (wearRatio >= 0.85) {
            score -= 14;
            factors.add(String.format("Mendekati interval servis (%.0f%% terpakai)", wearRatio * 100));
        }

        Optional<VehicleTelematicsDevice> devOpt = telematicsDeviceRepository.findByVehicleId(v.getId());
        Double coolantTemp = null;
        Double batteryV = null;
        String dtcCodes = null;

        if (devOpt.isPresent()) {
            VehicleTelematicsDevice dev = devOpt.get();
            coolantTemp = dev.getCoolantTempC();
            batteryV = dev.getBatteryVoltage();
            dtcCodes = dev.getActiveDtcCodes();

            if (coolantTemp != null && coolantTemp > 98.0) {
                score -= 25;
                factors.add(String.format("Suhu radiator tinggi (%.1f°C)", coolantTemp));
            }
            if (batteryV != null && batteryV < 11.8) {
                score -= 18;
                factors.add(String.format("Tegangan aki lemah (%.1fV)", batteryV));
            }
            if (dtcCodes != null && !dtcCodes.isBlank()) {
                score -= 22;
                factors.add("Kode error OBD-II aktif: " + dtcCodes);
            }
        }

        List<VehicleMaintenanceSchedule> schedules = maintenanceScheduleRepository
                .findByVehicleIdOrderByScheduledDateDesc(v.getId());
        long overdueCount = schedules.stream()
                .filter(s -> "OVERDUE".equalsIgnoreCase(s.getStatus()))
                .count();
        if (overdueCount > 0) {
            score -= (int) Math.min(20, overdueCount * 10);
            factors.add(overdueCount + " jadwal perawatan terlambat");
        }

        List<VehicleIncidentReport> incidents = incidentReportRepository
                .findByVehicleIdOrderByIncidentDateDesc(v.getId());
        long openIncidents = incidents.stream()
                .filter(inc -> !"RESOLVED".equalsIgnoreCase(inc.getStatus())
                        && !"REPAIRED".equalsIgnoreCase(inc.getStatus()))
                .count();
        if (openIncidents > 0) {
            score -= (int) Math.min(25, openIncidents * 15);
            factors.add(openIncidents + " laporan insiden kendaraan belum selesai");
        }

        List<VehicleFuelLog> fuelLogs = fuelLogRepository.findByVehicleIdOrderByLogDateDesc(v.getId());
        if (fuelLogs.size() >= 2
                && fuelLogs.get(0).getEfficiencyKmPerLiter() != null
                && fuelLogs.get(1).getEfficiencyKmPerLiter() != null) {
            double latestEff = fuelLogs.get(0).getEfficiencyKmPerLiter().doubleValue();
            double prevEff = fuelLogs.get(1).getEfficiencyKmPerLiter().doubleValue();
            if (prevEff > 0 && latestEff < prevEff * 0.80) {
                score -= 12;
                factors.add(String.format("Penurunan efisiensi BBM >20%% (%.1f → %.1f km/L)", prevEff, latestEff));
            }
        }

        score = Math.max(0, Math.min(100, score));

        String riskLevel;
        int windowDays;
        String recommendation;
        if (score < 45) {
            riskLevel = "CRITICAL";
            windowDays = 3;
            recommendation = "Segera kandangkan unit & jadwalkan inspeksi bengkel darurat.";
        } else if (score < 65) {
            riskLevel = "HIGH";
            windowDays = 7;
            recommendation = "Jadwalkan servis preventif dalam 7 hari ke depan sebelum rute jarak jauh.";
        } else if (score < 85) {
            riskLevel = "MEDIUM";
            windowDays = 21;
            recommendation = "Pantau telemetri rutin dan siapkan jadwal servis berkala.";
        } else {
            riskLevel = "LOW";
            windowDays = 60;
            recommendation = "Kondisi armada prima. Lanjutkan pemantauan standar.";
        }

        if (factors.isEmpty()) {
            factors.add("Seluruh indikator OBD-II, servis, dan BBM dalam batas normal");
        }

        return new PredictiveMaintenanceScoreDto(
                v.getId(),
                v.getRegistrationNumber(),
                v.getBrandModel(),
                v.getStatus().name(),
                score,
                riskLevel,
                windowDays,
                recommendation,
                factors,
                odo,
                coolantTemp,
                batteryV,
                dtcCodes
        );
    }

    // =========================================================================
    // HELPERS & MAPPERS
    // =========================================================================

    public static double haversineKm(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        return EARTH_RADIUS_KM * c;
    }

    private TelematicsDeviceDto toDeviceDto(VehicleTelematicsDevice d) {
        return new TelematicsDeviceDto(
                d.getId(),
                d.getVehicle().getId(),
                d.getVehicle().getRegistrationNumber(),
                d.getVehicle().getBrandModel(),
                d.getDeviceImei(),
                d.getHardwareModel(),
                d.getSimIccid(),
                d.getFirmwareVersion(),
                d.getStatus(),
                d.isIgnitionOn(),
                d.getEngineRpm(),
                d.getCoolantTempC(),
                d.getBatteryVoltage(),
                d.getFuelLevelPct(),
                d.getOdometerKm(),
                d.getLastLatitude(),
                d.getLastLongitude(),
                d.getLastSpeedKmh(),
                d.getActiveDtcCodes(),
                d.getLastHeartbeatAt()
        );
    }

    private GeofenceZoneDto toGeofenceDto(FleetGeofenceZone z) {
        return new GeofenceZoneDto(
                z.getId(),
                z.getName(),
                z.getZoneType(),
                z.getCenterLat(),
                z.getCenterLng(),
                z.getRadiusMeters(),
                z.getSpeedLimitKmh(),
                z.isActive(),
                z.isAlertOnEnter(),
                z.isAlertOnExit()
        );
    }

    private GeofenceBreachEventDto toBreachDto(GeofenceBreachEvent b) {
        return new GeofenceBreachEventDto(
                b.getId(),
                b.getGeofence().getId(),
                b.getGeofence().getName(),
                b.getVehicle().getId(),
                b.getVehicle().getRegistrationNumber(),
                b.getEventType(),
                b.getLatitude(),
                b.getLongitude(),
                b.getSpeedKmh(),
                b.getDistanceFromCenterM(),
                b.isAcknowledged(),
                b.getOccurredAt()
        );
    }

    private CustomerEtaNotificationDto toEtaDto(CustomerEtaNotification e) {
        return new CustomerEtaNotificationDto(
                e.getId(),
                e.getVehicle().getId(),
                e.getVehicle().getRegistrationNumber(),
                e.getDeliveryOrderNumber(),
                e.getCustomerName(),
                e.getCustomerPhone(),
                e.getDestinationLat(),
                e.getDestinationLng(),
                e.getDistanceRemainingKm(),
                e.getEstimatedMinutes(),
                e.getEtaTimestamp(),
                e.getTriggerThresholdMin(),
                e.getStatus(),
                e.getChannel(),
                e.getMessagePreview(),
                e.getSentAt()
        );
    }

    private double round1(double v) {
        return Math.round(v * 10.0) / 10.0;
    }

    private double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}
