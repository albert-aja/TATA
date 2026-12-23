package com.sms.fleet;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class FleetIntelligenceDto {

    private FleetIntelligenceDto() {
    }

    // --- 1. Dedicated In-Vehicle Telematics Hardware ---

    public record RegisterTelematicsDeviceRequest(
            UUID vehicleId,
            String deviceImei,
            String hardwareModel,
            String simIccid,
            String firmwareVersion
    ) {
    }

    public record TelematicsPacketRequest(
            String deviceImei,
            double latitude,
            double longitude,
            double speedKmh,
            boolean ignitionOn,
            Integer engineRpm,
            Double coolantTempC,
            Double batteryVoltage,
            Double fuelLevelPct,
            Integer odometerKm,
            String dtcFaultCodes
    ) {
    }

    public record TelematicsDeviceDto(
            UUID id,
            UUID vehicleId,
            String registrationNumber,
            String brandModel,
            String deviceImei,
            String hardwareModel,
            String simIccid,
            String firmwareVersion,
            String status,
            boolean ignitionOn,
            Integer engineRpm,
            Double coolantTempC,
            Double batteryVoltage,
            Double fuelLevelPct,
            Integer odometerKm,
            Double lastLatitude,
            Double lastLongitude,
            Double lastSpeedKmh,
            String activeDtcCodes,
            Instant lastHeartbeatAt
    ) {
    }

    public record TelematicsIngestResultDto(
            TelematicsDeviceDto device,
            List<GeofenceBreachEventDto> triggeredBreaches,
            List<CustomerEtaNotificationDto> updatedEtaNotifications
    ) {
    }

    // --- 2. Automated Customer Arrival Notifications (ETA) ---

    public record ScheduleCustomerEtaRequest(
            UUID vehicleId,
            String deliveryOrderNumber,
            String customerName,
            String customerPhone,
            double destinationLat,
            double destinationLng,
            Integer triggerThresholdMin,
            String channel
    ) {
    }

    public record CustomerEtaNotificationDto(
            UUID id,
            UUID vehicleId,
            String registrationNumber,
            String deliveryOrderNumber,
            String customerName,
            String customerPhone,
            double destinationLat,
            double destinationLng,
            double distanceRemainingKm,
            int estimatedMinutes,
            Instant etaTimestamp,
            int triggerThresholdMin,
            String status,
            String channel,
            String messagePreview,
            Instant sentAt
    ) {
    }

    // --- 3. Dynamic Geofencing ---

    public record CreateGeofenceZoneRequest(
            String name,
            String zoneType,
            double centerLat,
            double centerLng,
            double radiusMeters,
            Double speedLimitKmh,
            Boolean alertOnEnter,
            Boolean alertOnExit
    ) {
    }

    public record GeofenceZoneDto(
            UUID id,
            String name,
            String zoneType,
            double centerLat,
            double centerLng,
            double radiusMeters,
            Double speedLimitKmh,
            boolean active,
            boolean alertOnEnter,
            boolean alertOnExit
    ) {
    }

    public record GeofenceBreachEventDto(
            UUID id,
            UUID geofenceId,
            String geofenceName,
            UUID vehicleId,
            String registrationNumber,
            String eventType,
            double latitude,
            double longitude,
            double speedKmh,
            double distanceFromCenterM,
            boolean acknowledged,
            Instant occurredAt
    ) {
    }

    // --- 4. Route Optimization Algorithms (Nearest-Neighbor + 2-Opt) ---

    public record RouteStopInput(
            String stopId,
            String label,
            double latitude,
            double longitude,
            Integer priority
    ) {
    }

    public record RouteOptimizationRequest(
            double depotLat,
            double depotLng,
            Double averageSpeedKmh,
            Integer serviceMinutesPerStop,
            List<RouteStopInput> stops
    ) {
    }

    public record OptimizedRouteStopDto(
            int sequence,
            String stopId,
            String label,
            double latitude,
            double longitude,
            double legDistanceKm,
            double cumulativeDistanceKm,
            int estimatedArrivalMinutes
    ) {
    }

    public record OptimizedRouteResultDto(
            String algorithm,
            int stopCount,
            double baselineDistanceKm,
            double optimizedDistanceKm,
            double distanceSavedKm,
            double distanceSavedPercent,
            double estimatedFuelSavedLiters,
            int totalEstimatedMinutes,
            List<OptimizedRouteStopDto> orderedStops
    ) {
    }

    // --- 5. Predictive Fleet Maintenance ---

    public record PredictiveMaintenanceScoreDto(
            UUID vehicleId,
            String registrationNumber,
            String brandModel,
            String vehicleStatus,
            int healthScore,
            String riskLevel,
            int predictedFailureWindowDays,
            String recommendedAction,
            List<String> riskFactors,
            Integer odometerKm,
            Double coolantTempC,
            Double batteryVoltage,
            String activeDtcCodes
    ) {
    }
}
