import { useCallback, useEffect, useState } from "react";
import {
  Alert,
  Box,
  Button,
  Card,
  CardContent,
  Chip,
  Paper,
  Stack,
  Tab,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TableRow,
  Tabs,
  ToggleButton,
  ToggleButtonGroup,
  Typography,
} from "@mui/material";
import RefreshIcon from "@mui/icons-material/Refresh";
import { useSnackbar } from "notistack";
import { costingMarginApi } from "./api";
import type {
  CostReconciliationAlertDto,
  CostSnapshotDto,
  MarginRecordDto,
  MarginThresholdPolicyDto,
  OpeningCostEntryDto,
  ProfitabilityReportDto,
  PurchaseCostReferenceDto,
} from "./types";
import { t, useLanguage } from "../../lib/locale";

function fmtIdr(val: number | null | undefined): string {
  if (val === null || val === undefined) return "-";
  return new Intl.NumberFormat("id-ID", { style: "currency", currency: "IDR", maximumFractionDigits: 0 }).format(val);
}

function snapshotBadgeLabel(costType: string, costVersion: number): string {
  return `${costType} #${costVersion}`;
}

export default function CostMarginPage() {
  const language = useLanguage();
  const { enqueueSnackbar } = useSnackbar();
  const [tab, setTab] = useState(0);
  const [viewMode, setViewMode] = useState<"AS_ADJUSTED" | "AS_RECORDED">("AS_ADJUSTED");
  const [loading, setLoading] = useState(false);

  const [report, setReport] = useState<ProfitabilityReportDto | null>(null);
  const [margins, setMargins] = useState<MarginRecordDto[]>([]);
  const [snapshots, setSnapshots] = useState<CostSnapshotDto[]>([]);
  const [alerts, setAlerts] = useState<CostReconciliationAlertDto[]>([]);
  const [openingEntries, setOpeningEntries] = useState<OpeningCostEntryDto[]>([]);
  const [purchaseRefs, setPurchaseRefs] = useState<PurchaseCostReferenceDto[]>([]);
  const [policies, setPolicies] = useState<MarginThresholdPolicyDto[]>([]);

  const loadAll = useCallback(async (mode: "AS_ADJUSTED" | "AS_RECORDED") => {
    setLoading(true);
    try {
      const [rep, rec, snap, al, op, pr, pol] = await Promise.all([
        costingMarginApi.getProfitabilityReport({ viewMode: mode }),
        costingMarginApi.listMarginRecords({ viewMode: mode }),
        costingMarginApi.listSnapshots(),
        costingMarginApi.listAlerts("OPEN"),
        costingMarginApi.listOpeningEntries(),
        costingMarginApi.listPurchaseReferences(),
        costingMarginApi.listThresholdPolicies(),
      ]);
      setReport(rep);
      setMargins(rec);
      setSnapshots(snap);
      setAlerts(al);
      setOpeningEntries(op);
      setPurchaseRefs(pr);
      setPolicies(pol);
    } catch {
      enqueueSnackbar(t("Failed to load cost and margin workspace.", language), { variant: "error" });
    } finally {
      setLoading(false);
    }
  }, [enqueueSnackbar, language]);

  useEffect(() => {
    let active = true;
    void Promise.all([
      costingMarginApi.getProfitabilityReport({ viewMode }),
      costingMarginApi.listMarginRecords({ viewMode }),
      costingMarginApi.listSnapshots(),
      costingMarginApi.listAlerts("OPEN"),
      costingMarginApi.listOpeningEntries(),
      costingMarginApi.listPurchaseReferences(),
      costingMarginApi.listThresholdPolicies(),
    ])
      .then(([rep, rec, snap, al, op, pr, pol]) => {
        if (!active) return;
        setReport(rep);
        setMargins(rec);
        setSnapshots(snap);
        setAlerts(al);
        setOpeningEntries(op);
        setPurchaseRefs(pr);
        setPolicies(pol);
      })
      .catch(() => {
        if (active) {
          enqueueSnackbar(t("Failed to load cost and margin workspace.", language), { variant: "error" });
        }
      });
    return () => {
      active = false;
    };
  }, [viewMode, enqueueSnackbar, language]);

  const handleDecideOpening = async (id: string, approve: boolean) => {
    try {
      await costingMarginApi.decideOpeningEntry(id, approve);
      enqueueSnackbar(t("Decision saved.", language), { variant: "success" });
      await loadAll(viewMode);
    } catch {
      enqueueSnackbar(t("Failed to submit decision.", language), { variant: "error" });
    }
  };

  const handleDecidePurchaseRef = async (id: string, approve: boolean) => {
    try {
      await costingMarginApi.approvePurchaseReference(id, approve);
      enqueueSnackbar(t("Decision saved.", language), { variant: "success" });
      await loadAll(viewMode);
    } catch {
      enqueueSnackbar(t("Failed to submit decision.", language), { variant: "error" });
    }
  };

  const handleDecidePolicy = async (id: string, approve: boolean) => {
    try {
      await costingMarginApi.approveThresholdPolicy(id, approve);
      enqueueSnackbar(t("Decision saved.", language), { variant: "success" });
      await loadAll(viewMode);
    } catch {
      enqueueSnackbar(t("Failed to submit decision.", language), { variant: "error" });
    }
  };

  return (
    <Box sx={{ display: "flex", flexDirection: "column", gap: 3 }}>
      <Stack
        direction={{ xs: "column", sm: "row" }}
        spacing={2}
        sx={{ justifyContent: "space-between", alignItems: { sm: "center" } }}
      >
        <Box>
          <Typography variant="h5" sx={{ fontWeight: 700 }}>
            {t("Cost & Margin", language)}
          </Typography>
          <Typography variant="body2" color="text.secondary">
            {t("Commercial margins, immutable PMS cost snapshots, and price-approval thresholds", language)}
          </Typography>
        </Box>
        <Stack direction="row" spacing={1.5} sx={{ alignItems: "center" }}>
          <ToggleButtonGroup
            size="small"
            exclusive
            value={viewMode}
            onChange={(_, val: "AS_ADJUSTED" | "AS_RECORDED" | null) => {
              if (val) setViewMode(val);
            }}
          >
            <ToggleButton value="AS_ADJUSTED">{t("As-Adjusted", language)}</ToggleButton>
            <ToggleButton value="AS_RECORDED">{t("As-Recorded", language)}</ToggleButton>
          </ToggleButtonGroup>
          <Button
            variant="outlined"
            startIcon={<RefreshIcon />}
            disabled={loading}
            onClick={() => void loadAll(viewMode)}
          >
            {t("Refresh cost data", language)}
          </Button>
        </Stack>
      </Stack>

      {report && (
        <Box sx={{ display: "grid", gridTemplateColumns: { xs: "1fr", sm: "repeat(4, 1fr)" }, gap: 2 }}>
          <Card>
            <CardContent>
              <Typography variant="caption" color="text.secondary">
                {t("Known Cost Units", language)}
              </Typography>
              <Typography variant="h6" sx={{ fontWeight: 700 }}>
                {report.knownCostUnits} / {report.totalUnits}
              </Typography>
              <Typography variant="caption" color="text.secondary">
                {fmtIdr(report.totalGrossMarginKnown)}
              </Typography>
            </CardContent>
          </Card>
          <Card>
            <CardContent>
              <Typography variant="caption" color="text.secondary">
                {t("Known Margin %", language)}
              </Typography>
              <Typography variant="h6" sx={{ fontWeight: 700 }}>
                {report.knownMarginPct !== null ? `${report.knownMarginPct}%` : "-"}
              </Typography>
            </CardContent>
          </Card>
          <Card>
            <CardContent>
              <Typography variant="caption" color="text.secondary">
                {t("Indicative Margin (Estimated)", language)}
              </Typography>
              <Typography variant="h6" sx={{ fontWeight: 700 }}>
                {fmtIdr(report.totalIndicativeMargin)}
              </Typography>
              <Typography variant="caption" color="text.secondary">
                ({report.estimatedCostUnits})
              </Typography>
            </CardContent>
          </Card>
          <Card>
            <CardContent>
              <Typography variant="caption" color="text.secondary">
                {t("Uncosted Units (Pending/Unknown)", language)}
              </Typography>
              <Typography variant="h6" sx={{ fontWeight: 700 }}>
                {report.uncostedUnits}
              </Typography>
            </CardContent>
          </Card>
        </Box>
      )}

      <Paper sx={{ borderRadius: 2 }}>
        <Tabs value={tab} onChange={(_, v: number) => setTab(v)} variant="scrollable" scrollButtons="auto">
          <Tab label={`${t("Profitability & Margins", language)} (${margins.length})`} />
          <Tab label={`${t("PMS Cost Snapshots & Alerts", language)} (${snapshots.length})`} />
          <Tab label={`${t("Opening & Purchase Costs", language)} (${openingEntries.length + purchaseRefs.length})`} />
          <Tab label={`${t("Margin Threshold Policies", language)} (${policies.length})`} />
        </Tabs>

        {tab === 0 && (
          <TableContainer sx={{ p: 2 }}>
            <Table size="small">
              <TableHead>
                <TableRow>
                  <TableCell>{t("Stores", language)}</TableCell>
                  <TableCell>{t("Origin", language)}</TableCell>
                  <TableCell>{t("Cost Status", language)}</TableCell>
                  <TableCell align="right">{t("Net Product Price", language)}</TableCell>
                  <TableCell align="right">{t("Unit cost", language)}</TableCell>
                  <TableCell align="right">{t("Gross Margin %", language)}</TableCell>
                  <TableCell align="right">{t("Markup %", language)}</TableCell>
                </TableRow>
              </TableHead>
              <TableBody>
                {margins.length === 0 ? (
                  <TableRow>
                    <TableCell colSpan={7} align="center">
                      {t("No margin records recorded yet.", language)}
                    </TableCell>
                  </TableRow>
                ) : (
                  margins.map((m) => (
                    <TableRow key={m.id}>
                      <TableCell>{m.storeCode}</TableCell>
                      <TableCell>
                        <Chip size="small" label={`${m.costOrigin} / ${m.costType}`} />
                      </TableCell>
                      <TableCell>
                        <Chip
                          size="small"
                          color={m.costStatus === "KNOWN" ? "success" : m.costStatus === "ESTIMATED" ? "warning" : "default"}
                          label={m.costStatus}
                        />
                      </TableCell>
                      <TableCell align="right">{fmtIdr(m.netPrice)}</TableCell>
                      <TableCell align="right">{fmtIdr(m.costAmount)}</TableCell>
                      <TableCell align="right">{m.grossMarginPct !== null ? `${m.grossMarginPct}%` : "-"}</TableCell>
                      <TableCell align="right">{m.markupPct !== null ? `${m.markupPct}%` : "-"}</TableCell>
                    </TableRow>
                  ))
                )}
              </TableBody>
            </Table>
          </TableContainer>
        )}

        {tab === 1 && (
          <Box sx={{ p: 2, display: "flex", flexDirection: "column", gap: 2 }}>
            {alerts.length === 0 ? (
              <Alert severity="success">{t("No open cost reconciliation alerts.", language)}</Alert>
            ) : (
              alerts.map((al) => (
                <Alert key={al.id} severity="warning">
                  {al.alertType}: {al.details ?? "-"}
                </Alert>
              ))
            )}
            <TableContainer>
              <Table size="small">
                <TableHead>
                  <TableRow>
                    <TableCell>{t("PMS Item Code", language)}</TableCell>
                    <TableCell>{t("Cost Basis", language)}</TableCell>
                    <TableCell>{t("Factory / Store", language)}</TableCell>
                    <TableCell align="right">{t("Cost Per Base UoM", language)}</TableCell>
                    <TableCell>{t("Snapshot Ref", language)}</TableCell>
                  </TableRow>
                </TableHead>
                <TableBody>
                  {snapshots.length === 0 ? (
                    <TableRow>
                      <TableCell colSpan={5} align="center">
                        {t("No PMS cost snapshots ingested yet.", language)}
                      </TableCell>
                    </TableRow>
                  ) : (
                    snapshots.map((s) => (
                      <TableRow key={s.id}>
                        <TableCell>
                          {s.pmsItemCode ?? "-"} {s.lotNo ? `/ ${s.lotNo}` : ""} {s.serialNo ? `(${s.serialNo})` : ""}
                        </TableCell>
                        <TableCell>
                          <Chip size="small" label={snapshotBadgeLabel(s.costType, s.costVersion)} />
                        </TableCell>
                        <TableCell>{s.factoryRef ?? "-"}</TableCell>
                        <TableCell align="right">{fmtIdr(s.costPerBaseUom)} / {s.baseUom}</TableCell>
                        <TableCell>{s.sourceCostRef.slice(0, 8)}</TableCell>
                      </TableRow>
                    ))
                  )}
                </TableBody>
              </Table>
            </TableContainer>
          </Box>
        )}

        {tab === 2 && (
          <Box sx={{ p: 2, display: "flex", flexDirection: "column", gap: 3 }}>
            <Typography variant="subtitle1" sx={{ fontWeight: 600 }}>
              {t("Opening Cost Entries", language)}
            </Typography>
            <TableContainer>
              <Table size="small">
                <TableHead>
                  <TableRow>
                    <TableCell>{t("SMS Variant", language)}</TableCell>
                    <TableCell>{t("Origin", language)}</TableCell>
                    <TableCell align="right">{t("Amount / Unit", language)}</TableCell>
                    <TableCell>{t("State", language)}</TableCell>
                    <TableCell align="right">{t("Actions", language)}</TableCell>
                  </TableRow>
                </TableHead>
                <TableBody>
                  {openingEntries.map((o) => (
                    <TableRow key={o.id}>
                      <TableCell>{o.variantSku}</TableCell>
                      <TableCell>{o.costOrigin} ({o.costStatus})</TableCell>
                      <TableCell align="right">{fmtIdr(o.amountPerUnit)}</TableCell>
                      <TableCell><Chip size="small" label={o.state} /></TableCell>
                      <TableCell align="right">
                        {o.state === "DRAFT" && (
                          <Stack direction="row" spacing={1} sx={{ justifyContent: "flex-end" }}>
                            <Button size="small" onClick={() => void handleDecideOpening(o.id, true)}>
                              {t("Approve", language)}
                            </Button>
                            <Button size="small" color="error" onClick={() => void handleDecideOpening(o.id, false)}>
                              {t("Reject", language)}
                            </Button>
                          </Stack>
                        )}
                      </TableCell>
                    </TableRow>
                  ))}
                </TableBody>
              </Table>
            </TableContainer>

            <Typography variant="subtitle1" sx={{ fontWeight: 600 }}>
              {t("Purchase Cost References", language)}
            </Typography>
            <TableContainer>
              <Table size="small">
                <TableHead>
                  <TableRow>
                    <TableCell>{t("SMS Variant", language)}</TableCell>
                    <TableCell align="right">{t("Unit cost", language)}</TableCell>
                    <TableCell>{t("State", language)}</TableCell>
                    <TableCell align="right">{t("Actions", language)}</TableCell>
                  </TableRow>
                </TableHead>
                <TableBody>
                  {purchaseRefs.map((p) => (
                    <TableRow key={p.id}>
                      <TableCell>{p.variantSku}</TableCell>
                      <TableCell align="right">{fmtIdr(p.unitCost)}</TableCell>
                      <TableCell><Chip size="small" label={p.status} /></TableCell>
                      <TableCell align="right">
                        {p.status === "SUBMITTED" && (
                          <Button size="small" onClick={() => void handleDecidePurchaseRef(p.id, true)}>
                            {t("Approve", language)}
                          </Button>
                        )}
                      </TableCell>
                    </TableRow>
                  ))}
                </TableBody>
              </Table>
            </TableContainer>
          </Box>
        )}

        {tab === 3 && (
          <TableContainer sx={{ p: 2 }}>
            <Table size="small">
              <TableHead>
                <TableRow>
                  <TableCell>{t("Scope", language)}</TableCell>
                  <TableCell>{t("Origin", language)}</TableCell>
                  <TableCell>{t("On Unknown Cost", language)}</TableCell>
                  <TableCell>{t("Bands", language)}</TableCell>
                  <TableCell>{t("State", language)}</TableCell>
                  <TableCell align="right">{t("Actions", language)}</TableCell>
                </TableRow>
              </TableHead>
              <TableBody>
                {policies.map((pol) => (
                  <TableRow key={pol.id}>
                    <TableCell>{pol.name} ({pol.scopeType})</TableCell>
                    <TableCell>{pol.costOrigin}</TableCell>
                    <TableCell>{pol.onUnknownCost}</TableCell>
                    <TableCell>{pol.bands.map((b) => `${b.bandNo}:${b.action}`).join(", ")}</TableCell>
                    <TableCell><Chip size="small" label={pol.status} /></TableCell>
                    <TableCell align="right">
                      {pol.status === "SUBMITTED" && (
                        <Button size="small" onClick={() => void handleDecidePolicy(pol.id, true)}>
                          {t("Approve", language)}
                        </Button>
                      )}
                    </TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          </TableContainer>
        )}
      </Paper>
    </Box>
  );
}
