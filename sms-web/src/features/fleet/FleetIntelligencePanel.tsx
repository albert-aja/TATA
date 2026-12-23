import { useEffect, useState } from "react";
import {
  Alert,
  Box,
  Button,
  Card,
  CardContent,
  Chip,
  CircularProgress,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  LinearProgress,
  MenuItem,
  Paper,
  Stack,
  Switch,
  Tab,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TableRow,
  Tabs,
  TextField,
  Typography,
} from "@mui/material";
import SensorsIcon from "@mui/icons-material/Sensors";
import NotificationsActiveIcon from "@mui/icons-material/NotificationsActive";
import RadarIcon from "@mui/icons-material/Radar";
import AltRouteIcon from "@mui/icons-material/AltRoute";
import HealthAndSafetyIcon from "@mui/icons-material/HealthAndSafety";
import AddIcon from "@mui/icons-material/Add";
import RefreshIcon from "@mui/icons-material/Refresh";
import CheckIcon from "@mui/icons-material/Check";
import {
  fleetApi,
  type CustomerEtaNotificationDto,
  type GeofenceBreachEventDto,
  type GeofenceZoneDto,
  type OptimizedRouteResultDto,
  type PredictiveMaintenanceScoreDto,
  type RouteStopInput,
  type TelematicsDeviceDto,
  type VehicleDto,
} from "./fleetApi";
import { t } from "../../lib/locale";

interface FleetIntelligencePanelProps {
  vehicles: VehicleDto[];
}

const DEFAULT_SAMPLE_STOPS: RouteStopInput[] = [
  { stopId: "DO-101", label: "Pelanggan Kelapa Gading", latitude: -6.158, longitude: 106.905, priority: 1 },
  { stopId: "DO-102", label: "Pelanggan Kemang Selatan", latitude: -6.272, longitude: 106.815, priority: 1 },
  { stopId: "DO-103", label: "Pelanggan Sunter Jaya", latitude: -6.144, longitude: 106.869, priority: 1 },
  { stopId: "DO-104", label: "Pelanggan Tebet Barat", latitude: -6.235, longitude: 106.848, priority: 1 },
];

export default function FleetIntelligencePanel({ vehicles }: FleetIntelligencePanelProps) {
  const [subTab, setSubTab] = useState(0);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  // Pillar 1: Telematics Hardware
  const [devices, setDevices] = useState<TelematicsDeviceDto[]>([]);
  const [deviceDialogOpen, setDeviceDialogOpen] = useState(false);
  const [newDeviceVehicleId, setNewDeviceVehicleId] = useState("");
  const [newDeviceImei, setNewDeviceImei] = useState("");
  const [newDeviceModel, setNewDeviceModel] = useState("Teltonika FMB920");

  // Pillar 2: Customer ETA Notifications
  const [etas, setEtas] = useState<CustomerEtaNotificationDto[]>([]);
  const [etaDialogOpen, setEtaDialogOpen] = useState(false);
  const [etaVehicleId, setEtaVehicleId] = useState("");
  const [etaOrderNo, setEtaOrderNo] = useState("DO-2026-001");
  const [etaCustomerName, setEtaCustomerName] = useState("");
  const [etaCustomerPhone, setEtaCustomerPhone] = useState("+628123456789");
  const [etaLat, setEtaLat] = useState("-6.2200");
  const [etaLng, setEtaLng] = useState("106.8200");

  // Pillar 3: Dynamic Geofencing
  const [zones, setZones] = useState<GeofenceZoneDto[]>([]);
  const [breaches, setBreaches] = useState<GeofenceBreachEventDto[]>([]);
  const [zoneDialogOpen, setZoneDialogOpen] = useState(false);
  const [zoneName, setZoneName] = useState("");
  const [zoneType, setZoneType] = useState("SHOWROOM");
  const [zoneLat, setZoneLat] = useState("-6.2000");
  const [zoneLng, setZoneLng] = useState("106.8166");
  const [zoneRadius, setZoneRadius] = useState("500");
  const [zoneSpeedLimit, setZoneSpeedLimit] = useState("40");

  // Pillar 4: Route Optimizer
  const [stops, setStops] = useState<RouteStopInput[]>(DEFAULT_SAMPLE_STOPS);
  const [routeResult, setRouteResult] = useState<OptimizedRouteResultDto | null>(null);
  const [optimizing, setOptimizing] = useState(false);

  // Pillar 5: Predictive Maintenance
  const [scores, setScores] = useState<PredictiveMaintenanceScoreDto[]>([]);

  const loadAll = async () => {
    setLoading(true);
    setError(null);
    try {
      const [devRes, etaRes, zoneRes, breachRes, scoreRes] = await Promise.all([
        fleetApi.listTelematicsDevices().catch(() => []),
        fleetApi.listEtaNotifications().catch(() => []),
        fleetApi.listGeofenceZones().catch(() => []),
        fleetApi.listGeofenceBreaches().catch(() => []),
        fleetApi.getPredictiveMaintenanceScores().catch(() => []),
      ]);
      setDevices(devRes);
      setEtas(etaRes);
      setZones(zoneRes);
      setBreaches(breachRes);
      setScores(scoreRes);
    } catch {
      setError(t("Failed to load Fleet Intelligence data."));
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    void loadAll();
  }, []);

  const handleRegisterDevice = async () => {
    if (!newDeviceVehicleId || !newDeviceImei.trim()) return;
    await fleetApi.registerTelematicsDevice({
      vehicleId: newDeviceVehicleId,
      deviceImei: newDeviceImei.trim(),
      hardwareModel: newDeviceModel.trim() || "Teltonika FMB920",
      firmwareVersion: "v2.4.1",
    });
    setDeviceDialogOpen(false);
    setNewDeviceImei("");
    await loadAll();
  };

  const handleScheduleEta = async () => {
    if (!etaVehicleId || !etaCustomerName.trim()) return;
    await fleetApi.scheduleCustomerEta({
      vehicleId: etaVehicleId,
      deliveryOrderNumber: etaOrderNo.trim(),
      customerName: etaCustomerName.trim(),
      customerPhone: etaCustomerPhone.trim(),
      destinationLat: Number(etaLat) || -6.22,
      destinationLng: Number(etaLng) || 106.82,
      triggerThresholdMin: 15,
      channel: "WHATSAPP",
    });
    setEtaDialogOpen(false);
    setEtaCustomerName("");
    await loadAll();
  };

  const handleCreateZone = async () => {
    if (!zoneName.trim()) return;
    await fleetApi.createGeofenceZone({
      name: zoneName.trim(),
      zoneType,
      centerLat: Number(zoneLat) || -6.2,
      centerLng: Number(zoneLng) || 106.8166,
      radiusMeters: Number(zoneRadius) || 500,
      speedLimitKmh: zoneSpeedLimit ? Number(zoneSpeedLimit) : undefined,
      alertOnEnter: true,
      alertOnExit: true,
    });
    setZoneDialogOpen(false);
    setZoneName("");
    await loadAll();
  };

  const handleToggleZone = async (zone: GeofenceZoneDto) => {
    await fleetApi.toggleGeofenceZone(zone.id, !zone.active);
    await loadAll();
  };

  const handleAckBreach = async (breachId: string) => {
    await fleetApi.acknowledgeGeofenceBreach(breachId);
    await loadAll();
  };

  const handleOptimizeRoute = async () => {
    setOptimizing(true);
    try {
      const res = await fleetApi.optimizeDeliveryRoute({
        depotLat: -6.26,
        depotLng: 106.81,
        averageSpeedKmh: 30,
        serviceMinutesPerStop: 15,
        stops,
      });
      setRouteResult(res);
    } finally {
      setOptimizing(false);
    }
  };

  const riskChipColor = (risk: string): "error" | "warning" | "info" | "success" => {
    if (risk === "CRITICAL") return "error";
    if (risk === "HIGH") return "warning";
    if (risk === "MEDIUM") return "info";
    return "success";
  };

  return (
    <Box sx={{ p: { xs: 2, sm: 2.5 } }}>
      <Stack direction={{ xs: "column", sm: "row" }} justifyContent="space-between" alignItems={{ sm: "center" }} spacing={1.5} sx={{ mb: 2 }}>
        <Box>
          <Typography variant="h6" sx={{ fontWeight: 800 }}>
            {t("Fleet Intelligence & Telematics Hub")}
          </Typography>
          <Typography variant="caption" color="text.secondary">
            {t("OBD-II Hardware Telematics • Automated Customer ETA • Dynamic Geofencing • 2-Opt Route Optimization • Predictive Maintenance")}
          </Typography>
        </Box>
        <Button size="small" variant="outlined" startIcon={<RefreshIcon />} onClick={() => void loadAll()}>
          {t("Refresh")}
        </Button>
      </Stack>

      {error && (
        <Alert severity="error" sx={{ mb: 2 }}>
          {error}
        </Alert>
      )}

      {/* Summary KPI Row */}
      <Box sx={{ display: "grid", gridTemplateColumns: { xs: "repeat(2, 1fr)", md: "repeat(4, 1fr)" }, gap: 1.5, mb: 2 }}>
        <Card variant="outlined">
          <CardContent sx={{ py: 1.5 }}>
            <Typography variant="caption" color="text.secondary">{t("Telematics Units")}</Typography>
            <Typography variant="h5" sx={{ fontWeight: 800 }}>{devices.length}</Typography>
          </CardContent>
        </Card>
        <Card variant="outlined">
          <CardContent sx={{ py: 1.5 }}>
            <Typography variant="caption" color="text.secondary">{t("Active ETA Alerts")}</Typography>
            <Typography variant="h5" sx={{ fontWeight: 800 }}>{etas.length}</Typography>
          </CardContent>
        </Card>
        <Card variant="outlined">
          <CardContent sx={{ py: 1.5 }}>
            <Typography variant="caption" color="text.secondary">{t("Geofence Zones")}</Typography>
            <Typography variant="h5" sx={{ fontWeight: 800 }}>
              {zones.filter((z) => z.active).length} / {zones.length}
            </Typography>
          </CardContent>
        </Card>
        <Card variant="outlined">
          <CardContent sx={{ py: 1.5 }}>
            <Typography variant="caption" color="text.secondary">{t("High/Critical Risk Units")}</Typography>
            <Typography variant="h5" sx={{ fontWeight: 800, color: "error.main" }}>
              {scores.filter((s) => s.riskLevel === "CRITICAL" || s.riskLevel === "HIGH").length}
            </Typography>
          </CardContent>
        </Card>
      </Box>

      <Paper variant="outlined" sx={{ borderRadius: 2 }}>
        <Tabs value={subTab} onChange={(_, v) => setSubTab(v)} variant="scrollable" scrollButtons="auto" sx={{ px: 1.5, borderBottom: 1, borderColor: "divider" }}>
          <Tab label={t("Telematics Hardware")} icon={<SensorsIcon fontSize="small" />} iconPosition="start" />
          <Tab label={t("Customer Arrival ETA")} icon={<NotificationsActiveIcon fontSize="small" />} iconPosition="start" />
          <Tab label={t("Dynamic Geofencing")} icon={<RadarIcon fontSize="small" />} iconPosition="start" />
          <Tab label={t("Route Optimizer (2-Opt)")} icon={<AltRouteIcon fontSize="small" />} iconPosition="start" />
          <Tab label={t("Predictive Maintenance")} icon={<HealthAndSafetyIcon fontSize="small" />} iconPosition="start" />
        </Tabs>

        {loading && <LinearProgress />}

        {/* SUB-TAB 0: TELEMATICS HARDWARE */}
        {subTab === 0 && (
          <Box sx={{ p: 2 }}>
            <Stack direction="row" justifyContent="space-between" alignItems="center" sx={{ mb: 1.5 }}>
              <Typography variant="subtitle2" sx={{ fontWeight: 700 }}>
                {t("Registered In-Vehicle OBD-II / GPS Hardware Units")}
              </Typography>
              <Button size="small" variant="contained" startIcon={<AddIcon />} onClick={() => setDeviceDialogOpen(true)}>
                {t("Register Hardware")}
              </Button>
            </Stack>
            <TableContainer>
              <Table size="small">
                <TableHead>
                  <TableRow>
                    <TableCell>{t("Vehicle")}</TableCell>
                    <TableCell>{t("IMEI / Model")}</TableCell>
                    <TableCell>{t("Ignition & Speed")}</TableCell>
                    <TableCell>{t("OBD-II Sensors")}</TableCell>
                    <TableCell>{t("DTC Faults")}</TableCell>
                  </TableRow>
                </TableHead>
                <TableBody>
                  {devices.length === 0 ? (
                    <TableRow>
                      <TableCell colSpan={5} align="center">
                        <Typography variant="caption" color="text.secondary">
                          {t("No telematics hardware units registered yet.")}
                        </Typography>
                      </TableCell>
                    </TableRow>
                  ) : (
                    devices.map((d) => (
                      <TableRow key={d.id}>
                        <TableCell>
                          <Typography variant="body2" sx={{ fontWeight: 700 }}>{d.registrationNumber}</Typography>
                          <Typography variant="caption" color="text.secondary">{d.brandModel}</Typography>
                        </TableCell>
                        <TableCell>
                          <Typography variant="body2">{d.deviceImei}</Typography>
                          <Typography variant="caption" color="text.secondary">{d.hardwareModel}</Typography>
                        </TableCell>
                        <TableCell>
                          <Chip size="small" label={d.ignitionOn ? "ON" : "OFF"} color={d.ignitionOn ? "success" : "default"} sx={{ mr: 1 }} />
                          <span>{d.lastSpeedKmh ?? 0} km/h</span>
                        </TableCell>
                        <TableCell>
                          <Typography variant="caption">
                            {`${d.coolantTempC ?? "-"}°C • ${d.batteryVoltage ?? "-"}V • Fuel ${d.fuelLevelPct ?? "-"}%`}
                          </Typography>
                        </TableCell>
                        <TableCell>
                          {d.activeDtcCodes ? (
                            <Chip size="small" color="error" label={d.activeDtcCodes} />
                          ) : (
                            <Chip size="small" color="success" variant="outlined" label={t("Clear")} />
                          )}
                        </TableCell>
                      </TableRow>
                    ))
                  )}
                </TableBody>
              </Table>
            </TableContainer>
          </Box>
        )}

        {/* SUB-TAB 1: AUTOMATED CUSTOMER ARRIVAL ETA */}
        {subTab === 1 && (
          <Box sx={{ p: 2 }}>
            <Stack direction="row" justifyContent="space-between" alignItems="center" sx={{ mb: 1.5 }}>
              <Typography variant="subtitle2" sx={{ fontWeight: 700 }}>
                {t("Automated Customer Arrival Notifications (ETA)")}
              </Typography>
              <Button size="small" variant="contained" startIcon={<AddIcon />} onClick={() => setEtaDialogOpen(true)}>
                {t("Schedule ETA Alert")}
              </Button>
            </Stack>
            <TableContainer>
              <Table size="small">
                <TableHead>
                  <TableRow>
                    <TableCell>{t("DO & Customer")}</TableCell>
                    <TableCell>{t("Vehicle")}</TableCell>
                    <TableCell>{t("Remaining")}</TableCell>
                    <TableCell>{t("Status")}</TableCell>
                    <TableCell>{t("Message Preview")}</TableCell>
                  </TableRow>
                </TableHead>
                <TableBody>
                  {etas.length === 0 ? (
                    <TableRow>
                      <TableCell colSpan={5} align="center">
                        <Typography variant="caption" color="text.secondary">
                          {t("No automated ETA alerts scheduled.")}
                        </Typography>
                      </TableCell>
                    </TableRow>
                  ) : (
                    etas.map((e) => (
                      <TableRow key={e.id}>
                        <TableCell>
                          <Typography variant="body2" sx={{ fontWeight: 700 }}>{e.deliveryOrderNumber}</Typography>
                          <Typography variant="caption" color="text.secondary">{`${e.customerName} (${e.customerPhone})`}</Typography>
                        </TableCell>
                        <TableCell>{e.registrationNumber}</TableCell>
                        <TableCell>{`${e.distanceRemainingKm} km (~${e.estimatedMinutes} min)`}</TableCell>
                        <TableCell>
                          <Chip
                            size="small"
                            label={e.status}
                            color={e.status === "ARRIVED" ? "success" : e.status === "SENT" ? "info" : "default"}
                          />
                        </TableCell>
                        <TableCell>
                          <Typography variant="caption">{e.messagePreview}</Typography>
                        </TableCell>
                      </TableRow>
                    ))
                  )}
                </TableBody>
              </Table>
            </TableContainer>
          </Box>
        )}

        {/* SUB-TAB 2: DYNAMIC GEOFENCING */}
        {subTab === 2 && (
          <Box sx={{ p: 2 }}>
            <Stack direction="row" justifyContent="space-between" alignItems="center" sx={{ mb: 1.5 }}>
              <Typography variant="subtitle2" sx={{ fontWeight: 700 }}>
                {t("Dynamic Geofence Zones & Breach Events")}
              </Typography>
              <Button size="small" variant="contained" startIcon={<AddIcon />} onClick={() => setZoneDialogOpen(true)}>
                {t("Add Geofence Zone")}
              </Button>
            </Stack>
            <TableContainer sx={{ mb: 2 }}>
              <Table size="small">
                <TableHead>
                  <TableRow>
                    <TableCell>{t("Zone Name")}</TableCell>
                    <TableCell>{t("Type")}</TableCell>
                    <TableCell>{t("Radius")}</TableCell>
                    <TableCell>{t("Speed Limit")}</TableCell>
                    <TableCell>{t("Active")}</TableCell>
                  </TableRow>
                </TableHead>
                <TableBody>
                  {zones.map((z) => (
                    <TableRow key={z.id}>
                      <TableCell sx={{ fontWeight: 700 }}>{z.name}</TableCell>
                      <TableCell><Chip size="small" label={z.zoneType} /></TableCell>
                      <TableCell>{`${z.radiusMeters} m`}</TableCell>
                      <TableCell>{z.speedLimitKmh ? `${z.speedLimitKmh} km/h` : "-"}</TableCell>
                      <TableCell>
                        <Switch size="small" checked={z.active} onChange={() => void handleToggleZone(z)} />
                      </TableCell>
                    </TableRow>
                  ))}
                </TableBody>
              </Table>
            </TableContainer>

            <Typography variant="subtitle2" sx={{ fontWeight: 700, mb: 1 }}>
              {t("Recent Geofence Breach & Speeding Events")}
            </Typography>
            <Stack spacing={1}>
              {breaches.length === 0 ? (
                <Typography variant="caption" color="text.secondary">{t("No geofence breach events recorded.")}</Typography>
              ) : (
                breaches.map((b) => (
                  <Paper key={b.id} variant="outlined" sx={{ p: 1.5, display: "flex", justifyContent: "space-between", alignItems: "center" }}>
                    <Box>
                      <Typography variant="body2" sx={{ fontWeight: 700 }}>
                        {`${b.registrationNumber} — ${b.eventType} @ ${b.geofenceName}`}
                      </Typography>
                      <Typography variant="caption" color="text.secondary">
                        {`${b.speedKmh} km/h • ${b.distanceFromCenterM} m from center`}
                      </Typography>
                    </Box>
                    {!b.acknowledged ? (
                      <Button size="small" variant="outlined" startIcon={<CheckIcon />} onClick={() => void handleAckBreach(b.id)}>
                        {t("Acknowledge")}
                      </Button>
                    ) : (
                      <Chip size="small" color="success" label={t("Acknowledged")} />
                    )}
                  </Paper>
                ))
              )}
            </Stack>
          </Box>
        )}

        {/* SUB-TAB 3: ROUTE OPTIMIZATION (NEAREST-NEIGHBOR + 2-OPT) */}
        {subTab === 3 && (
          <Box sx={{ p: 2 }}>
            <Stack direction="row" justifyContent="space-between" alignItems="center" sx={{ mb: 1.5 }}>
              <Box>
                <Typography variant="subtitle2" sx={{ fontWeight: 700 }}>
                  {t("Multi-Stop Delivery Route Optimizer (Nearest-Neighbor + 2-Opt)")}
                </Typography>
                <Typography variant="caption" color="text.secondary">
                  {t("Reorders delivery stops from depot to minimize total travel distance and fuel usage.")}
                </Typography>
              </Box>
              <Button
                size="small"
                variant="contained"
                startIcon={optimizing ? <CircularProgress size={14} color="inherit" /> : <AltRouteIcon />}
                disabled={optimizing || stops.length === 0}
                onClick={() => void handleOptimizeRoute()}
              >
                {t("Optimize Route")}
              </Button>
            </Stack>

            {routeResult && (
              <Alert severity="success" sx={{ mb: 2 }}>
                {`Optimized ${routeResult.stopCount} stops: ${routeResult.baselineDistanceKm} km → ${routeResult.optimizedDistanceKm} km (Saved ${routeResult.distanceSavedKm} km / ${routeResult.distanceSavedPercent}% • Est. ${routeResult.estimatedFuelSavedLiters} L fuel saved)`}
              </Alert>
            )}

            <TableContainer>
              <Table size="small">
                <TableHead>
                  <TableRow>
                    <TableCell>{t("Seq")}</TableCell>
                    <TableCell>{t("Stop ID")}</TableCell>
                    <TableCell>{t("Destination")}</TableCell>
                    <TableCell>{t("Leg Distance")}</TableCell>
                    <TableCell>{t("Est. Arrival")}</TableCell>
                  </TableRow>
                </TableHead>
                <TableBody>
                  {(routeResult ? routeResult.orderedStops : stops.map((s, idx) => ({
                    sequence: idx + 1,
                    stopId: s.stopId,
                    label: s.label,
                    latitude: s.latitude,
                    longitude: s.longitude,
                    legDistanceKm: 0,
                    cumulativeDistanceKm: 0,
                    estimatedArrivalMinutes: 0,
                  }))).map((st) => (
                    <TableRow key={st.stopId}>
                      <TableCell sx={{ fontWeight: 700 }}>#{st.sequence}</TableCell>
                      <TableCell>{st.stopId}</TableCell>
                      <TableCell>{st.label}</TableCell>
                      <TableCell>{st.legDistanceKm > 0 ? `${st.legDistanceKm} km` : "-"}</TableCell>
                      <TableCell>{st.estimatedArrivalMinutes > 0 ? `+${st.estimatedArrivalMinutes} min` : "-"}</TableCell>
                    </TableRow>
                  ))}
                </TableBody>
              </Table>
            </TableContainer>
          </Box>
        )}

        {/* SUB-TAB 4: PREDICTIVE FLEET MAINTENANCE */}
        {subTab === 4 && (
          <Box sx={{ p: 2 }}>
            <Typography variant="subtitle2" sx={{ fontWeight: 700, mb: 1.5 }}>
              {t("Predictive Fleet Maintenance & Health Risk Forecast")}
            </Typography>
            <TableContainer>
              <Table size="small">
                <TableHead>
                  <TableRow>
                    <TableCell>{t("Vehicle")}</TableCell>
                    <TableCell>{t("Health Score")}</TableCell>
                    <TableCell>{t("Risk Level")}</TableCell>
                    <TableCell>{t("Failure Window")}</TableCell>
                    <TableCell>{t("Risk Factors & Action")}</TableCell>
                  </TableRow>
                </TableHead>
                <TableBody>
                  {scores.length === 0 ? (
                    <TableRow>
                      <TableCell colSpan={5} align="center">
                        <Typography variant="caption" color="text.secondary">
                          {t("No vehicles evaluated yet.")}
                        </Typography>
                      </TableCell>
                    </TableRow>
                  ) : (
                    scores.map((s) => (
                      <TableRow key={s.vehicleId}>
                        <TableCell>
                          <Typography variant="body2" sx={{ fontWeight: 700 }}>{s.registrationNumber}</Typography>
                          <Typography variant="caption" color="text.secondary">{s.brandModel}</Typography>
                        </TableCell>
                        <TableCell sx={{ minWidth: 130 }}>
                          <Typography variant="caption" sx={{ fontWeight: 700 }}>{`${s.healthScore} / 100`}</Typography>
                          <LinearProgress
                            variant="determinate"
                            value={s.healthScore}
                            color={riskChipColor(s.riskLevel)}
                            sx={{ height: 6, borderRadius: 3 }}
                          />
                        </TableCell>
                        <TableCell>
                          <Chip size="small" label={s.riskLevel} color={riskChipColor(s.riskLevel)} />
                        </TableCell>
                        <TableCell>{`~${s.predictedFailureWindowDays} days`}</TableCell>
                        <TableCell>
                          <Typography variant="caption" sx={{ display: "block", fontWeight: 600 }}>
                            {s.recommendedAction}
                          </Typography>
                          <Typography variant="caption" color="text.secondary">
                            {s.riskFactors.join(" • ")}
                          </Typography>
                        </TableCell>
                      </TableRow>
                    ))
                  )}
                </TableBody>
              </Table>
            </TableContainer>
          </Box>
        )}
      </Paper>

      {/* Register Telematics Hardware Dialog */}
      <Dialog open={deviceDialogOpen} onClose={() => setDeviceDialogOpen(false)} fullWidth maxWidth="xs">
        <DialogTitle>{t("Register Telematics Hardware")}</DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ mt: 1 }}>
            <TextField select label={t("Vehicle")} value={newDeviceVehicleId} onChange={(e) => setNewDeviceVehicleId(e.target.value)} size="small" fullWidth>
              {vehicles.map((v) => (
                <MenuItem key={v.id} value={v.id}>{`${v.registrationNumber} - ${v.brandModel}`}</MenuItem>
              ))}
            </TextField>
            <TextField label={t("Device IMEI")} value={newDeviceImei} onChange={(e) => setNewDeviceImei(e.target.value)} size="small" fullWidth />
            <TextField label={t("Hardware Model")} value={newDeviceModel} onChange={(e) => setNewDeviceModel(e.target.value)} size="small" fullWidth />
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setDeviceDialogOpen(false)}>{t("Cancel")}</Button>
          <Button variant="contained" onClick={() => void handleRegisterDevice()}>{t("Save")}</Button>
        </DialogActions>
      </Dialog>

      {/* Schedule Customer ETA Dialog */}
      <Dialog open={etaDialogOpen} onClose={() => setEtaDialogOpen(false)} fullWidth maxWidth="xs">
        <DialogTitle>{t("Schedule Customer ETA Alert")}</DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ mt: 1 }}>
            <TextField select label={t("Vehicle")} value={etaVehicleId} onChange={(e) => setEtaVehicleId(e.target.value)} size="small" fullWidth>
              {vehicles.map((v) => (
                <MenuItem key={v.id} value={v.id}>{`${v.registrationNumber} - ${v.brandModel}`}</MenuItem>
              ))}
            </TextField>
            <TextField label={t("Delivery Order Number")} value={etaOrderNo} onChange={(e) => setEtaOrderNo(e.target.value)} size="small" fullWidth />
            <TextField label={t("Customer Name")} value={etaCustomerName} onChange={(e) => setEtaCustomerName(e.target.value)} size="small" fullWidth />
            <TextField label={t("Customer Phone")} value={etaCustomerPhone} onChange={(e) => setEtaCustomerPhone(e.target.value)} size="small" fullWidth />
            <Stack direction="row" spacing={1}>
              <TextField label="Lat" value={etaLat} onChange={(e) => setEtaLat(e.target.value)} size="small" fullWidth />
              <TextField label="Lng" value={etaLng} onChange={(e) => setEtaLng(e.target.value)} size="small" fullWidth />
            </Stack>
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setEtaDialogOpen(false)}>{t("Cancel")}</Button>
          <Button variant="contained" onClick={() => void handleScheduleEta()}>{t("Schedule")}</Button>
        </DialogActions>
      </Dialog>

      {/* Create Geofence Zone Dialog */}
      <Dialog open={zoneDialogOpen} onClose={() => setZoneDialogOpen(false)} fullWidth maxWidth="xs">
        <DialogTitle>{t("Create Dynamic Geofence Zone")}</DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ mt: 1 }}>
            <TextField label={t("Zone Name")} value={zoneName} onChange={(e) => setZoneName(e.target.value)} size="small" fullWidth />
            <TextField select label={t("Zone Type")} value={zoneType} onChange={(e) => setZoneType(e.target.value)} size="small" fullWidth>
              <MenuItem value="SHOWROOM">SHOWROOM</MenuItem>
              <MenuItem value="DEPOT">DEPOT</MenuItem>
              <MenuItem value="DELIVERY_HUB">DELIVERY_HUB</MenuItem>
              <MenuItem value="RESTRICTED_ZONE">RESTRICTED_ZONE</MenuItem>
            </TextField>
            <Stack direction="row" spacing={1}>
              <TextField label="Center Lat" value={zoneLat} onChange={(e) => setZoneLat(e.target.value)} size="small" fullWidth />
              <TextField label="Center Lng" value={zoneLng} onChange={(e) => setZoneLng(e.target.value)} size="small" fullWidth />
            </Stack>
            <Stack direction="row" spacing={1}>
              <TextField label="Radius (m)" value={zoneRadius} onChange={(e) => setZoneRadius(e.target.value)} size="small" fullWidth />
              <TextField label="Speed Limit (km/h)" value={zoneSpeedLimit} onChange={(e) => setZoneSpeedLimit(e.target.value)} size="small" fullWidth />
            </Stack>
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setZoneDialogOpen(false)}>{t("Cancel")}</Button>
          <Button variant="contained" onClick={() => void handleCreateZone()}>{t("Create")}</Button>
        </DialogActions>
      </Dialog>
    </Box>
  );
}
