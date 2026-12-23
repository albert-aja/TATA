package com.sms.fleet;

import com.sms.fleet.FleetIntelligenceDto.CreateGeofenceZoneRequest;
import com.sms.fleet.FleetIntelligenceDto.CustomerEtaNotificationDto;
import com.sms.fleet.FleetIntelligenceDto.GeofenceBreachEventDto;
import com.sms.fleet.FleetIntelligenceDto.GeofenceZoneDto;
import com.sms.fleet.FleetIntelligenceDto.OptimizedRouteResultDto;
import com.sms.fleet.FleetIntelligenceDto.PredictiveMaintenanceScoreDto;
import com.sms.fleet.FleetIntelligenceDto.RegisterTelematicsDeviceRequest;
import com.sms.fleet.FleetIntelligenceDto.RouteOptimizationRequest;
import com.sms.fleet.FleetIntelligenceDto.ScheduleCustomerEtaRequest;
import com.sms.fleet.FleetIntelligenceDto.TelematicsDeviceDto;
import com.sms.fleet.FleetIntelligenceDto.TelematicsIngestResultDto;
import com.sms.fleet.FleetIntelligenceDto.TelematicsPacketRequest;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/fleet/intelligence")
@RequiredArgsConstructor
public class FleetIntelligenceController {

    private final FleetIntelligenceService fleetIntelligenceService;

    // 1. Dedicated In-Vehicle Telematics Hardware
    @GetMapping("/telematics/devices")
    public List<TelematicsDeviceDto> listTelematicsDevices() {
        return fleetIntelligenceService.listTelematicsDevices();
    }

    @PostMapping("/telematics/devices")
    @ResponseStatus(HttpStatus.CREATED)
    public TelematicsDeviceDto registerTelematicsDevice(@RequestBody RegisterTelematicsDeviceRequest request) {
        return fleetIntelligenceService.registerTelematicsDevice(request);
    }

    @PostMapping("/telematics/ingest")
    public TelematicsIngestResultDto ingestTelematicsPacket(@RequestBody TelematicsPacketRequest packet) {
        return fleetIntelligenceService.ingestTelematicsPacket(packet);
    }

    // 2. Automated Customer Arrival Notifications (ETA)
    @GetMapping("/eta")
    public List<CustomerEtaNotificationDto> listEtaNotifications() {
        return fleetIntelligenceService.listEtaNotifications();
    }

    @PostMapping("/eta")
    @ResponseStatus(HttpStatus.CREATED)
    public CustomerEtaNotificationDto scheduleCustomerEta(@RequestBody ScheduleCustomerEtaRequest request) {
        return fleetIntelligenceService.scheduleCustomerEta(request);
    }

    // 3. Dynamic Geofencing
    @GetMapping("/geofences")
    public List<GeofenceZoneDto> listGeofences() {
        return fleetIntelligenceService.listGeofenceZones();
    }

    @PostMapping("/geofences")
    @ResponseStatus(HttpStatus.CREATED)
    public GeofenceZoneDto createGeofence(@RequestBody CreateGeofenceZoneRequest request) {
        return fleetIntelligenceService.createGeofenceZone(request);
    }

    @PatchMapping("/geofences/{id}/toggle")
    public GeofenceZoneDto toggleGeofence(@PathVariable UUID id, @RequestParam boolean active) {
        return fleetIntelligenceService.toggleGeofenceZone(id, active);
    }

    @GetMapping("/geofences/breaches")
    public List<GeofenceBreachEventDto> listGeofenceBreaches() {
        return fleetIntelligenceService.listGeofenceBreaches();
    }

    @PatchMapping("/geofences/breaches/{id}/ack")
    public GeofenceBreachEventDto acknowledgeBreach(@PathVariable UUID id) {
        return fleetIntelligenceService.acknowledgeBreach(id);
    }

    // 4. Route Optimization Algorithms (Nearest-Neighbor + 2-Opt)
    @PostMapping("/routes/optimize")
    public OptimizedRouteResultDto optimizeRoute(@RequestBody RouteOptimizationRequest request) {
        return fleetIntelligenceService.optimizeDeliveryRoute(request);
    }

    // 5. Predictive Fleet Maintenance
    @GetMapping("/predictive-maintenance")
    public List<PredictiveMaintenanceScoreDto> getPredictiveMaintenanceScores() {
        return fleetIntelligenceService.getPredictiveMaintenanceScores();
    }
}
