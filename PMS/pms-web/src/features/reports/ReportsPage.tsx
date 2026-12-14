import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import {
  Alert, Box, Button, Chip, MenuItem, Paper, Stack, Tab, Table, TableBody, TableCell,
  TableContainer, TableHead, TableRow, Tabs, TextField, Typography,
} from "@mui/material";
import { useAuthStore } from "../../store/authStore";
import { orgApi } from "../org/api";
import { reportsApi } from "./api";
import {
  useCostVarianceReport,
  useDispatchReport,
  useInventoryReport,
  useOeeReport,
  useProductionReport,
  useQualityReport,
} from "./hooks";

type TabId = "inventory" | "production" | "oee" | "quality" | "dispatch" | "cost";

const isoDateOffset = (days: number) => new Date(Date.now() + days * 86400000).toISOString().slice(0, 10);

const errMsg = (e: unknown) =>
  (e as { response?: { data?: { message?: string } } } | null)?.response?.data?.message ?? "Export failed";

function KpiCard({ label, value }: { label: string; value: string | number }) {
  return (
    <Paper variant="outlined" sx={{ px: 2, py: 1.5, minWidth: 145 }}>
      <Typography variant="caption" color="text.secondary">{label}</Typography>
      <Typography variant="h6">{value}</Typography>
    </Paper>
  );
}

export default function ReportsPage() {
  const hasPermission = useAuthStore((s) => s.hasPermission);
  const canExport = hasPermission("REPORT_EXPORT");

  const tabs: Array<{ id: TabId; label: string; enabled: boolean }> = [
    { id: "inventory", label: "Inventory", enabled: hasPermission("INV_VIEW") },
    { id: "production", label: "Production & WIP", enabled: hasPermission("WO_VIEW") },
    { id: "oee", label: "OEE-lite", enabled: hasPermission("WO_VIEW") },
    { id: "quality", label: "Quality", enabled: hasPermission("QC_VIEW") },
    { id: "dispatch", label: "Dispatch", enabled: hasPermission("SHIP_VIEW") },
    { id: "cost", label: "Cost variance", enabled: hasPermission("COST_ANALYZE") },
  ];
  const visibleTabs = tabs.filter((t) => t.enabled);

  const [selectedTab, setSelectedTab] = useState<TabId>("inventory");
  const activeTab: TabId | null = visibleTabs.some((t) => t.id === selectedTab)
    ? selectedTab
    : (visibleTabs[0]?.id ?? null);

  const [factoryId, setFactoryId] = useState("");
  const [from, setFrom] = useState(() => isoDateOffset(-30));
  const [to, setTo] = useState(() => isoDateOffset(0));
  const [invClass, setInvClass] = useState("");
  const [exportError, setExportError] = useState<string | null>(null);

  const factories = useQuery({ queryKey: ["factories"], queryFn: orgApi.factories });
  const factoryFilter = factoryId || undefined;

  const invQ = useInventoryReport(factoryFilter, invClass || undefined, activeTab === "inventory");
  const prodQ = useProductionReport(factoryFilter, from || undefined, to || undefined, activeTab === "production");
  const oeeQ = useOeeReport(factoryFilter, from || undefined, to || undefined, activeTab === "oee");
  const qcQ = useQualityReport(factoryFilter, from || undefined, to || undefined, activeTab === "quality");
  const shipQ = useDispatchReport(factoryFilter, from || undefined, to || undefined, activeTab === "dispatch");
  const costQ = useCostVarianceReport(factoryFilter, activeTab === "cost");

  const handleExport = async () => {
    if (!activeTab) return;
    setExportError(null);
    try {
      switch (activeTab) {
        case "inventory":
          await reportsApi.downloadCsv(
            "/api/v1/reports/inventory.csv",
            { factoryId: factoryFilter, inventoryClass: invClass || undefined },
            "inventory-report.csv",
          );
          break;
        case "production":
          await reportsApi.downloadCsv(
            "/api/v1/reports/production.csv",
            { factoryId: factoryFilter, from: from || undefined, to: to || undefined },
            "production-report.csv",
          );
          break;
        case "oee":
          await reportsApi.downloadCsv(
            "/api/v1/reports/oee.csv",
            { factoryId: factoryFilter, from: from || undefined, to: to || undefined },
            "oee-lite-report.csv",
          );
          break;
        case "quality":
          await reportsApi.downloadCsv(
            "/api/v1/reports/quality.csv",
            { factoryId: factoryFilter, from: from || undefined, to: to || undefined },
            "quality-report.csv",
          );
          break;
        case "dispatch":
          await reportsApi.downloadCsv(
            "/api/v1/reports/dispatch.csv",
            { factoryId: factoryFilter, from: from || undefined, to: to || undefined },
            "dispatch-report.csv",
          );
          break;
        case "cost":
          await reportsApi.downloadCsv(
            "/api/v1/reports/cost-variance.csv",
            { factoryId: factoryFilter },
            "cost-variance-report.csv",
          );
          break;
      }
    } catch (e) {
      setExportError(errMsg(e));
    }
  };

  if (visibleTabs.length === 0 || !activeTab) {
    return (
      <Box>
        <Typography variant="h5" sx={{ mb: 2 }}>Operational reports</Typography>
        <Alert severity="info">You have `REPORT_VIEW` without domain permissions (`INV_VIEW`, `WO_VIEW`, `QC_VIEW`, `SHIP_VIEW`, or `COST_ANALYZE`).</Alert>
      </Box>
    );
  }

  return (
    <Box>
      <Stack direction="row" sx={{ alignItems: "center", justifyContent: "space-between", mb: 2, flexWrap: "wrap", gap: 1 }}>
        <Typography variant="h5">Operational reports</Typography>
        {canExport && (
          <Button variant="contained" onClick={() => void handleExport()}>Export CSV</Button>
        )}
      </Stack>

      {exportError && <Alert severity="error" sx={{ mb: 2 }}>{exportError}</Alert>}

      <Tabs value={activeTab} onChange={(_, v) => setSelectedTab(v as TabId)} sx={{ mb: 2, borderBottom: 1, borderColor: "divider" }}>
        {visibleTabs.map((t) => <Tab key={t.id} value={t.id} label={t.label} />)}
      </Tabs>

      <Stack direction="row" spacing={2} sx={{ mb: 3, flexWrap: "wrap" }}>
        <TextField select size="small" label="Factory" value={factoryId} sx={{ minWidth: 200 }} onChange={(e) => setFactoryId(e.target.value)}>
          <MenuItem value="">All permitted factories</MenuItem>
          {(factories.data ?? []).map((f) => <MenuItem key={f.id} value={f.id}>{f.code} – {f.name}</MenuItem>)}
        </TextField>

        {activeTab === "inventory" && (
          <TextField select size="small" label="Inventory class" value={invClass} sx={{ minWidth: 160 }} onChange={(e) => setInvClass(e.target.value)}>
            <MenuItem value="">All classes</MenuItem>
            {["RAW", "PACKAGING", "WIP", "FG", "QUARANTINE", "IN_TRANSIT_OUT", "REJECTED", "SCRAP"].map((c) => (
              <MenuItem key={c} value={c}>{c}</MenuItem>
            ))}
          </TextField>
        )}

        {(activeTab === "production" || activeTab === "oee" || activeTab === "quality" || activeTab === "dispatch") && (
          <>
            <TextField
              size="small"
              type="date"
              label="From"
              value={from}
              onChange={(e) => setFrom(e.target.value)}
              slotProps={{ inputLabel: { shrink: true } }}
            />
            <TextField
              size="small"
              type="date"
              label="To"
              value={to}
              onChange={(e) => setTo(e.target.value)}
              slotProps={{ inputLabel: { shrink: true } }}
            />
          </>
        )}
      </Stack>

      {activeTab === "inventory" && invQ.data && (
        <Box>
          <Stack direction="row" spacing={2} sx={{ mb: 2, flexWrap: "wrap" }}>
            <KpiCard label="On hand" value={invQ.data.totalOnHandBase} />
            <KpiCard label="Available" value={invQ.data.totalAvailableBase} />
            <KpiCard label="Reserved" value={invQ.data.totalReservedBase} />
            <KpiCard label="Quarantined" value={invQ.data.totalQuarantinedBase} />
            <KpiCard label="Expired" value={invQ.data.totalExpiredBase} />
          </Stack>
          <TableContainer component={Paper}>
            <Table size="small">
              <TableHead>
                <TableRow>
                  <TableCell>Item</TableCell>
                  <TableCell>Class</TableCell>
                  <TableCell align="right">On hand</TableCell>
                  <TableCell align="right">Reserved</TableCell>
                  <TableCell align="right">Available</TableCell>
                  <TableCell align="right">Quarantined</TableCell>
                  <TableCell align="right">Expired</TableCell>
                  <TableCell align="right">Lots</TableCell>
                </TableRow>
              </TableHead>
              <TableBody>
                {invQ.data.rows.map((r) => (
                  <TableRow key={`${r.factoryId}-${r.itemId}-${r.inventoryClass}`}>
                    <TableCell>{r.itemCode} – {r.itemName}</TableCell>
                    <TableCell>{r.inventoryClass}</TableCell>
                    <TableCell align="right">{r.onHandBase} {r.baseUom}</TableCell>
                    <TableCell align="right">{r.reservedBase} {r.baseUom}</TableCell>
                    <TableCell align="right">{r.availableBase} {r.baseUom}</TableCell>
                    <TableCell align="right">{r.quarantinedBase}</TableCell>
                    <TableCell align="right">{r.expiredBase}</TableCell>
                    <TableCell align="right">{r.lotCount}</TableCell>
                  </TableRow>
                ))}
                {invQ.data.rows.length === 0 && (
                  <TableRow><TableCell colSpan={8}>No stock balances in scope.</TableCell></TableRow>
                )}
              </TableBody>
            </Table>
          </TableContainer>
        </Box>
      )}

      {activeTab === "production" && prodQ.data && (
        <Box>
          <Stack direction="row" spacing={2} sx={{ mb: 2, flexWrap: "wrap" }}>
            <KpiCard label="Active WOs" value={prodQ.data.activeWorkOrders} />
            <KpiCard label="Open WIP (base)" value={prodQ.data.openWipQtyBase} />
            <KpiCard label="Total output" value={prodQ.data.totalOutputQtyBase} />
            <KpiCard label="Total scrap" value={prodQ.data.totalScrapQtyBase} />
            <KpiCard label="Yield %" value={prodQ.data.overallYieldPct != null ? `${prodQ.data.overallYieldPct}%` : "–"} />
            <KpiCard label="On-time WO %" value={prodQ.data.onTimePct != null ? `${prodQ.data.onTimePct}%` : "–"} />
          </Stack>
          <TableContainer component={Paper}>
            <Table size="small">
              <TableHead>
                <TableRow>
                  <TableCell>Product</TableCell>
                  <TableCell align="right">Output qty</TableCell>
                  <TableCell align="right">Scrap qty</TableCell>
                  <TableCell align="right">Yield %</TableCell>
                </TableRow>
              </TableHead>
              <TableBody>
                {prodQ.data.itemYields.map((r) => (
                  <TableRow key={r.itemId}>
                    <TableCell>{r.itemCode} – {r.itemName}</TableCell>
                    <TableCell align="right">{r.outputQtyBase}</TableCell>
                    <TableCell align="right">{r.scrapQtyBase}</TableCell>
                    <TableCell align="right">{r.yieldPct != null ? `${r.yieldPct}%` : "–"}</TableCell>
                  </TableRow>
                ))}
                {prodQ.data.itemYields.length === 0 && (
                  <TableRow><TableCell colSpan={4}>No production output or scrap in selected period.</TableCell></TableRow>
                )}
              </TableBody>
            </Table>
          </TableContainer>
        </Box>
      )}

      {activeTab === "oee" && oeeQ.data && (
        <Box>
          <Stack direction="row" spacing={2} sx={{ mb: 2, flexWrap: "wrap" }}>
            <KpiCard label="Computed workstations" value={oeeQ.data.computedWorkstations} />
            <KpiCard label="Insufficient data" value={oeeQ.data.insufficientDataWorkstations} />
          </Stack>
          <TableContainer component={Paper}>
            <Table size="small">
              <TableHead>
                <TableRow>
                  <TableCell>Workstation</TableCell>
                  <TableCell align="right">Shift min</TableCell>
                  <TableCell align="right">Unplanned DT (m)</TableCell>
                  <TableCell align="right">Good / Defect</TableCell>
                  <TableCell align="right">A %</TableCell>
                  <TableCell align="right">P %</TableCell>
                  <TableCell align="right">Q %</TableCell>
                  <TableCell align="right">OEE %</TableCell>
                  <TableCell>Status</TableCell>
                </TableRow>
              </TableHead>
              <TableBody>
                {oeeQ.data.workstations.map((w) => (
                  <TableRow key={w.workstationId}>
                    <TableCell>{w.workstationCode} – {w.workstationName}</TableCell>
                    <TableCell align="right">{w.plannedShiftMinutes}</TableCell>
                    <TableCell align="right">{w.unplannedDowntimeMinutes}</TableCell>
                    <TableCell align="right">{w.goodQtyBase} / {w.defectQtyBase}</TableCell>
                    <TableCell align="right">{w.availabilityPct != null ? `${w.availabilityPct}%` : "–"}</TableCell>
                    <TableCell align="right">{w.performancePct != null ? `${w.performancePct}%` : "–"}</TableCell>
                    <TableCell align="right">{w.qualityPct != null ? `${w.qualityPct}%` : "–"}</TableCell>
                    <TableCell align="right">{w.oeePct != null ? `${w.oeePct}%` : "–"}</TableCell>
                    <TableCell>
                      {w.dataStatus === "COMPUTED"
                        ? <Chip size="small" color="success" label="Computed" />
                        : (
                          <Stack direction="row" spacing={1} sx={{ alignItems: "center" }}>
                            <Chip size="small" color="warning" label="Insufficient data" />
                            <Typography variant="caption" color="text.secondary">{w.insufficientReason}</Typography>
                          </Stack>
                        )}
                    </TableCell>
                  </TableRow>
                ))}
                {oeeQ.data.workstations.length === 0 && (
                  <TableRow><TableCell colSpan={9}>No active workstations found.</TableCell></TableRow>
                )}
              </TableBody>
            </Table>
          </TableContainer>
        </Box>
      )}

      {activeTab === "quality" && qcQ.data && (
        <Box>
          <Stack direction="row" spacing={2} sx={{ mb: 2, flexWrap: "wrap" }}>
            <KpiCard label="Inspections" value={qcQ.data.totalInspections} />
            <KpiCard label="Pass rate %" value={qcQ.data.overallPassRatePct != null ? `${qcQ.data.overallPassRatePct}%` : "–"} />
            <KpiCard label="Failed" value={qcQ.data.failedInspections} />
            <KpiCard label="Open NCRs" value={qcQ.data.openNcrCount} />
            <KpiCard label="Open recalls" value={qcQ.data.openRecallCount} />
          </Stack>
          <Typography variant="h6" sx={{ mb: 1 }}>Inspections by stage</Typography>
          <TableContainer component={Paper} sx={{ mb: 3 }}>
            <Table size="small">
              <TableHead>
                <TableRow>
                  <TableCell>Type</TableCell>
                  <TableCell align="right">Total</TableCell>
                  <TableCell align="right">Passed</TableCell>
                  <TableCell align="right">Failed</TableCell>
                  <TableCell align="right">Conditional</TableCell>
                  <TableCell align="right">Open</TableCell>
                  <TableCell align="right">Pass rate</TableCell>
                </TableRow>
              </TableHead>
              <TableBody>
                {qcQ.data.byType.map((t) => (
                  <TableRow key={t.inspectionType}>
                    <TableCell>{t.inspectionType}</TableCell>
                    <TableCell align="right">{t.total}</TableCell>
                    <TableCell align="right">{t.passed}</TableCell>
                    <TableCell align="right">{t.failed}</TableCell>
                    <TableCell align="right">{t.conditional}</TableCell>
                    <TableCell align="right">{t.open}</TableCell>
                    <TableCell align="right">{t.passRatePct != null ? `${t.passRatePct}%` : "–"}</TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          </TableContainer>
          <Typography variant="h6" sx={{ mb: 1 }}>Top defects</Typography>
          <TableContainer component={Paper}>
            <Table size="small">
              <TableHead>
                <TableRow>
                  <TableCell>Code</TableCell>
                  <TableCell>Defect</TableCell>
                  <TableCell>Category</TableCell>
                  <TableCell align="right">Occurrences</TableCell>
                  <TableCell align="right">Total qty</TableCell>
                </TableRow>
              </TableHead>
              <TableBody>
                {qcQ.data.topDefects.map((d) => (
                  <TableRow key={d.defectCodeId}>
                    <TableCell>{d.code}</TableCell>
                    <TableCell>{d.name}</TableCell>
                    <TableCell>{d.category}</TableCell>
                    <TableCell align="right">{d.occurrences}</TableCell>
                    <TableCell align="right">{d.totalQty}</TableCell>
                  </TableRow>
                ))}
                {qcQ.data.topDefects.length === 0 && (
                  <TableRow><TableCell colSpan={5}>No defects recorded in period.</TableCell></TableRow>
                )}
              </TableBody>
            </Table>
          </TableContainer>
        </Box>
      )}

      {activeTab === "dispatch" && shipQ.data && (
        <Box>
          <Stack direction="row" spacing={2} sx={{ mb: 2, flexWrap: "wrap" }}>
            <KpiCard label="Total shipments" value={shipQ.data.totalShipments} />
            <KpiCard label="Dispatched+" value={shipQ.data.dispatchedShipments} />
            <KpiCard label="Closed" value={shipQ.data.closedShipments} />
            <KpiCard label="Pallets" value={shipQ.data.totalPallets} />
            <KpiCard label="Dispatched qty" value={shipQ.data.totalDispatchedQtyBase} />
            <KpiCard label="Received qty" value={shipQ.data.totalReceivedQtyBase} />
          </Stack>
          <TableContainer component={Paper}>
            <Table size="small">
              <TableHead>
                <TableRow>
                  <TableCell>Transfer type</TableCell>
                  <TableCell>Status</TableCell>
                  <TableCell align="right">Shipments</TableCell>
                  <TableCell align="right">Dispatched qty</TableCell>
                  <TableCell align="right">Received qty</TableCell>
                </TableRow>
              </TableHead>
              <TableBody>
                {shipQ.data.breakdown.map((b) => (
                  <TableRow key={`${b.transferType}-${b.status}`}>
                    <TableCell>{b.transferType}</TableCell>
                    <TableCell>{b.status}</TableCell>
                    <TableCell align="right">{b.shipmentCount}</TableCell>
                    <TableCell align="right">{b.dispatchedQtyBase}</TableCell>
                    <TableCell align="right">{b.receivedQtyBase}</TableCell>
                  </TableRow>
                ))}
                {shipQ.data.breakdown.length === 0 && (
                  <TableRow><TableCell colSpan={5}>No shipments in selected period.</TableCell></TableRow>
                )}
              </TableBody>
            </Table>
          </TableContainer>
        </Box>
      )}

      {activeTab === "cost" && costQ.data && (
        <Box>
          <Stack direction="row" spacing={2} sx={{ mb: 2, flexWrap: "wrap" }}>
            <KpiCard label="Standard total" value={costQ.data.totalStandardAmount} />
            <KpiCard label="Actual total" value={costQ.data.totalActualAmount} />
            <KpiCard label="Net variance" value={costQ.data.totalVarianceAmount} />
          </Stack>
          <TableContainer component={Paper}>
            <Table size="small">
              <TableHead>
                <TableRow>
                  <TableCell>Variance type</TableCell>
                  <TableCell>Element</TableCell>
                  <TableCell align="right">Standard</TableCell>
                  <TableCell align="right">Actual</TableCell>
                  <TableCell align="right">Variance</TableCell>
                  <TableCell>Outcome</TableCell>
                </TableRow>
              </TableHead>
              <TableBody>
                {costQ.data.rows.map((v) => (
                  <TableRow key={v.id}>
                    <TableCell>{v.varianceType}</TableCell>
                    <TableCell>{v.costElement}</TableCell>
                    <TableCell align="right">{v.standardAmount}</TableCell>
                    <TableCell align="right">{v.actualAmount}</TableCell>
                    <TableCell align="right">{v.varianceAmount}</TableCell>
                    <TableCell>
                      <Chip size="small" color={v.favourable ? "success" : "error"} label={v.favourable ? "Favourable" : "Unfavourable"} />
                    </TableCell>
                  </TableRow>
                ))}
                {costQ.data.rows.length === 0 && (
                  <TableRow><TableCell colSpan={6}>No finalized production cost variances found.</TableCell></TableRow>
                )}
              </TableBody>
            </Table>
          </TableContainer>
        </Box>
      )}
    </Box>
  );
}
