// @vitest-environment jsdom
import { render, screen, fireEvent, waitFor, cleanup } from "@testing-library/react";
import { describe, it, expect, vi, beforeEach, afterEach } from "vitest";
import FleetIntelligencePanel from "./FleetIntelligencePanel";
import { fleetApi } from "./fleetApi";

vi.mock("./fleetApi", async (importOriginal) => {
  const actual = await importOriginal<typeof import("./fleetApi")>();
  return {
    ...actual,
    fleetApi: {
      ...actual.fleetApi,
      listTelematicsDevices: vi.fn(),
      listEtaNotifications: vi.fn(),
      listGeofenceZones: vi.fn(),
      listGeofenceBreaches: vi.fn(),
      getPredictiveMaintenanceScores: vi.fn(),
      optimizeDeliveryRoute: vi.fn(),
      acknowledgeGeofenceBreach: vi.fn(),
    },
  };
});

describe("FleetIntelligencePanel (Q.12)", () => {
  beforeEach(() => {
    vi.mocked(fleetApi.listTelematicsDevices).mockResolvedValue([
      {
        id: "dev-1",
        vehicleId: "veh-1",
        registrationNumber: "B 9201 TTA",
        brandModel: "Mitsubishi Colt Diesel",
        deviceImei: "352093089123456",
        hardwareModel: "Teltonika FMB920",
        status: "ACTIVE",
        ignitionOn: true,
        coolantTempC: 92,
        batteryVoltage: 13.7,
        fuelLevelPct: 68,
        lastSpeedKmh: 45,
        activeDtcCodes: "P0217",
      },
    ]);
    vi.mocked(fleetApi.listEtaNotifications).mockResolvedValue([
      {
        id: "eta-1",
        vehicleId: "veh-1",
        registrationNumber: "B 9201 TTA",
        deliveryOrderNumber: "DO-2026-881",
        customerName: "Budi Santoso",
        customerPhone: "+628123456789",
        destinationLat: -6.22,
        destinationLng: 106.82,
        distanceRemainingKm: 3.4,
        estimatedMinutes: 8,
        triggerThresholdMin: 15,
        status: "SENT",
        channel: "WHATSAPP",
        messagePreview: "Halo Budi Santoso, armada diperkirakan tiba ~8 menit.",
      },
    ]);
    vi.mocked(fleetApi.listGeofenceZones).mockResolvedValue([
      {
        id: "gz-1",
        name: "Showroom Pusat",
        zoneType: "SHOWROOM",
        centerLat: -6.2,
        centerLng: 106.8166,
        radiusMeters: 500,
        speedLimitKmh: 40,
        active: true,
        alertOnEnter: true,
        alertOnExit: true,
      },
    ]);
    vi.mocked(fleetApi.listGeofenceBreaches).mockResolvedValue([
      {
        id: "br-1",
        geofenceId: "gz-1",
        geofenceName: "Showroom Pusat",
        vehicleId: "veh-1",
        registrationNumber: "B 9201 TTA",
        eventType: "SPEEDING_IN_ZONE",
        latitude: -6.2005,
        longitude: 106.8166,
        speedKmh: 58,
        distanceFromCenterM: 60,
        acknowledged: false,
        occurredAt: new Date().toISOString(),
      },
    ]);
    vi.mocked(fleetApi.getPredictiveMaintenanceScores).mockResolvedValue([
      {
        vehicleId: "veh-1",
        registrationNumber: "B 9201 TTA",
        brandModel: "Mitsubishi Colt Diesel",
        vehicleStatus: "IN_USE",
        healthScore: 38,
        riskLevel: "CRITICAL",
        predictedFailureWindowDays: 3,
        recommendedAction: "Segera kandangkan unit & jadwalkan inspeksi bengkel darurat.",
        riskFactors: ["Suhu radiator tinggi (104.5°C)", "Kode error OBD-II aktif: P0217"],
      },
    ]);
    vi.mocked(fleetApi.optimizeDeliveryRoute).mockResolvedValue({
      algorithm: "NEAREST_NEIGHBOR_2OPT",
      stopCount: 4,
      baselineDistanceKm: 42.5,
      optimizedDistanceKm: 28.0,
      distanceSavedKm: 14.5,
      distanceSavedPercent: 34.1,
      estimatedFuelSavedLiters: 2.03,
      totalEstimatedMinutes: 112,
      orderedStops: [
        { sequence: 1, stopId: "DO-102", label: "Pelanggan Kemang Selatan", latitude: -6.272, longitude: 106.815, legDistanceKm: 1.5, cumulativeDistanceKm: 1.5, estimatedArrivalMinutes: 3 },
      ],
    });
  });

  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it("renders Telematics Hardware units and KPI summary cards", async () => {
    render(<FleetIntelligencePanel vehicles={[]} />);

    await waitFor(() => {
      expect(screen.getByText("352093089123456")).toBeDefined();
      expect(screen.getByText("Teltonika FMB920")).toBeDefined();
      expect(screen.getByText("P0217")).toBeDefined();
    });
  });

  it("displays automated Customer ETA notifications and Dynamic Geofence breaches", async () => {
    render(<FleetIntelligencePanel vehicles={[]} />);

    await waitFor(() => expect(screen.getByText("352093089123456")).toBeDefined());

    fireEvent.click(screen.getByRole("tab", { name: /Customer Arrival ETA/i }));
    expect(screen.getByText("DO-2026-881")).toBeDefined();
    expect(screen.getByText("SENT")).toBeDefined();

    fireEvent.click(screen.getByRole("tab", { name: /Dynamic Geofencing/i }));
    expect(screen.getByText("Showroom Pusat")).toBeDefined();
    expect(screen.getByText(/SPEEDING_IN_ZONE/i)).toBeDefined();
  });

  it("runs 2-Opt Route Optimization and renders Predictive Maintenance CRITICAL alert", async () => {
    render(<FleetIntelligencePanel vehicles={[]} />);

    await waitFor(() => expect(screen.getByText("352093089123456")).toBeDefined());

    fireEvent.click(screen.getByRole("tab", { name: /Route Optimizer/i }));
    fireEvent.click(screen.getByRole("button", { name: /Optimize Route/i }));

    await waitFor(() => {
      expect(screen.getByText(/Saved 14.5 km \/ 34.1%/i)).toBeDefined();
    });

    fireEvent.click(screen.getByRole("tab", { name: /Predictive Maintenance/i }));
    expect(screen.getByText("CRITICAL")).toBeDefined();
    expect(screen.getByText("38 / 100")).toBeDefined();
    expect(screen.getByText("~3 days")).toBeDefined();
  });
});
