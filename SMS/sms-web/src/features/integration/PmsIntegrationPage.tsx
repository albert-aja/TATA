import { useCallback, useEffect, useState } from "react";
import {
  Alert,
  Box,
  Button,
  Checkbox,
  Chip,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  FormControlLabel,
  MenuItem,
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
  TextField,
  Typography,
} from "@mui/material";
import RefreshIcon from "@mui/icons-material/Refresh";
import SyncIcon from "@mui/icons-material/Sync";
import AddLinkIcon from "@mui/icons-material/AddLink";
import ReplayIcon from "@mui/icons-material/Replay";
import RuleIcon from "@mui/icons-material/Rule";
import { useSnackbar } from "notistack";
import { pmsIntegrationApi } from "./api";
import type {
  InboundShipmentDetailDto,
  InboundShipmentSummaryDto,
  LocationLinkDto,
  OutboxEventDto,
  PartnerDto,
  ProductLinkDto,
  ReceiveInboundLineInput,
} from "./types";
import { storesApi } from "../stores/api";
import type { Store } from "../stores/types";
import { productsApi } from "../products/api";
import type { Product, ProductVariant } from "../products/types";
import { t, useLanguage } from "../../lib/locale";

export default function PmsIntegrationPage() {
  const language = useLanguage();
  const { enqueueSnackbar } = useSnackbar();
  const [tab, setTab] = useState(0);
  const [loading, setLoading] = useState(false);

  const [shipments, setShipments] = useState<InboundShipmentSummaryDto[]>([]);
  const [productLinks, setProductLinks] = useState<ProductLinkDto[]>([]);
  const [locationLinks, setLocationLinks] = useState<LocationLinkDto[]>([]);
  const [partners, setPartners] = useState<PartnerDto[]>([]);
  const [outbox, setOutbox] = useState<OutboxEventDto[]>([]);
  const [stores, setStores] = useState<Store[]>([]);

  const [selectedDetail, setSelectedDetail] = useState<InboundShipmentDetailDto | null>(null);
  const [receiveLines, setReceiveLines] = useState<Record<string, ReceiveInboundLineInput>>({});
  const [intercompanyAck, setIntercompanyAck] = useState(false);
  const [receiveNotes, setReceiveNotes] = useState("");
  const [submitting, setSubmitting] = useState(false);

  // Create Product Link dialog state
  const [productLinkOpen, setProductLinkOpen] = useState(false);
  const [pmsItemCode, setPmsItemCode] = useState("");
  const [pmsGtin, setPmsGtin] = useState("");
  const [pmsFactoryRef, setPmsFactoryRef] = useState("");
  const [productQuery, setProductQuery] = useState("");
  const [productResults, setProductResults] = useState<Product[]>([]);
  const [variantOptions, setVariantOptions] = useState<ProductVariant[]>([]);
  const [selectedVariantId, setSelectedVariantId] = useState("");
  const [linkStoreId, setLinkStoreId] = useState("");
  const [qtyNumerator, setQtyNumerator] = useState("1");
  const [qtyDenominator, setQtyDenominator] = useState("1");
  const [serialRequired, setSerialRequired] = useState(false);

  // Create Location Link dialog state
  const [locationLinkOpen, setLocationLinkOpen] = useState(false);
  const [shipToCode, setShipToCode] = useState("");
  const [locFactoryRef, setLocFactoryRef] = useState("");
  const [locStoreId, setLocStoreId] = useState("");

  // Partner dialog state
  const [partnerOpen, setPartnerOpen] = useState(false);
  const [partnerCode, setPartnerCode] = useState("PMS_MAIN");
  const [partnerName, setPartnerName] = useState("Main PMS Factory");
  const [partnerBaseUrl, setPartnerBaseUrl] = useState("http://localhost:8081");
  const [partnerSecretRef, setPartnerSecretRef] = useState("pms-main");
  const [partnerEnabled, setPartnerEnabled] = useState(false);

  const loadAll = useCallback(async () => {
    setLoading(true);
    try {
      const [s, pl, ll, pt, ob, st] = await Promise.all([
        pmsIntegrationApi.listInboundShipments(),
        pmsIntegrationApi.listProductLinks(),
        pmsIntegrationApi.listLocationLinks(),
        pmsIntegrationApi.listPartners(),
        pmsIntegrationApi.listOutbox(),
        storesApi.list().catch(() => [] as Store[]),
      ]);
      setShipments(s);
      setProductLinks(pl);
      setLocationLinks(ll);
      setPartners(pt);
      setOutbox(ob);
      setStores(st);
    } catch {
      enqueueSnackbar(t("Failed to load integration workspace.", language), { variant: "error" });
    } finally {
      setLoading(false);
    }
  }, [enqueueSnackbar, language]);

  useEffect(() => {
    let active = true;
    void Promise.resolve().then(() => {
      if (active) {
        void loadAll();
      }
    });
    return () => {
      active = false;
    };
  }, [loadAll]);

  const openShipmentDetail = async (id: string) => {
    try {
      const detail = await pmsIntegrationApi.getInboundShipment(id);
      setSelectedDetail(detail);
      setIntercompanyAck(detail.summary.intercompanyAcknowledged);
      setReceiveNotes("");
      const init: Record<string, ReceiveInboundLineInput> = {};
      for (const line of detail.lines) {
        const remaining = Math.max(0, line.qtyExpected - line.qtyReceived - line.qtyRejected);
        init[line.id] = {
          lineId: line.id,
          qtyReceived: remaining,
          qtyRejected: 0,
          varianceReason: "",
          serialsReceived: line.expectedSerials,
        };
      }
      setReceiveLines(init);
    } catch {
      enqueueSnackbar(t("Failed to load shipment detail.", language), { variant: "error" });
    }
  };

  const handleRemap = async (id: string) => {
    try {
      await pmsIntegrationApi.remapInboundShipment(id);
      enqueueSnackbar(t("Shipment links re-evaluated.", language), { variant: "success" });
      await loadAll();
      if (selectedDetail?.summary.id === id) {
        await openShipmentDetail(id);
      }
    } catch {
      enqueueSnackbar(t("Failed to remap shipment.", language), { variant: "error" });
    }
  };

  const handleConfirmReceive = async () => {
    if (!selectedDetail) return;
    setSubmitting(true);
    try {
      const lines = Object.values(receiveLines).filter((l) => l.qtyReceived > 0 || l.qtyRejected > 0);
      await pmsIntegrationApi.receiveInboundShipment(selectedDetail.summary.id, {
        intercompanyAcknowledged: intercompanyAck,
        notes: receiveNotes || undefined,
        lines,
      });
      enqueueSnackbar(t("Inbound shipment received and queued for PMS acknowledgement.", language), {
        variant: "success",
      });
      setSelectedDetail(null);
      await loadAll();
    } catch {
      enqueueSnackbar(t("Failed to receive inbound shipment.", language), { variant: "error" });
    } finally {
      setSubmitting(false);
    }
  };

  const handleSearchProducts = async (query: string) => {
    setProductQuery(query);
    if (query.trim().length < 2) {
      setProductResults([]);
      return;
    }
    try {
      const found = await productsApi.search(query.trim());
      setProductResults(found);
      if (found.length > 0) {
        const vars = await productsApi.listVariants(found[0].id);
        setVariantOptions(vars);
        if (vars.length > 0 && !selectedVariantId) {
          setSelectedVariantId(vars[0].id);
        }
      }
    } catch {
      setProductResults([]);
    }
  };

  const handleSelectProduct = async (productId: string) => {
    try {
      const vars = await productsApi.listVariants(productId);
      setVariantOptions(vars);
      if (vars.length > 0) {
        setSelectedVariantId(vars[0].id);
      }
    } catch {
      setVariantOptions([]);
    }
  };

  const handleCreateProductLink = async () => {
    if (!pmsItemCode.trim() || !selectedVariantId) return;
    try {
      await pmsIntegrationApi.createProductLink({
        producerFactoryRef: pmsFactoryRef.trim() || undefined,
        producerItemCode: pmsItemCode.trim(),
        producerGtin: pmsGtin.trim() || undefined,
        productVariantId: selectedVariantId,
        storeId: linkStoreId || undefined,
        qtyNumerator: Number(qtyNumerator) || 1,
        qtyDenominator: Number(qtyDenominator) || 1,
        serialRequired,
        lotRequired: true,
        priority: 100,
      });
      enqueueSnackbar(t("Product link created.", language), { variant: "success" });
      setProductLinkOpen(false);
      setPmsItemCode("");
      setPmsGtin("");
      setPmsFactoryRef("");
      await loadAll();
    } catch {
      enqueueSnackbar(t("Failed to create product link.", language), { variant: "error" });
    }
  };

  const handleCreateLocationLink = async () => {
    if (!shipToCode.trim() || !locStoreId) return;
    try {
      await pmsIntegrationApi.createLocationLink({
        shipToCode: shipToCode.trim(),
        factoryRef: locFactoryRef.trim() || undefined,
        storeId: locStoreId,
      });
      enqueueSnackbar(t("Location link created.", language), { variant: "success" });
      setLocationLinkOpen(false);
      setShipToCode("");
      setLocFactoryRef("");
      await loadAll();
    } catch {
      enqueueSnackbar(t("Failed to create location link.", language), { variant: "error" });
    }
  };

  const handleSavePartner = async () => {
    try {
      await pmsIntegrationApi.upsertPartner({
        code: partnerCode,
        name: partnerName,
        partnerType: "PMS",
        baseUrl: partnerBaseUrl,
        secretRef: partnerSecretRef,
        enabled: partnerEnabled,
      });
      enqueueSnackbar(t("Partner configuration saved.", language), { variant: "success" });
      setPartnerOpen(false);
      await loadAll();
    } catch {
      enqueueSnackbar(t("Failed to save partner configuration.", language), { variant: "error" });
    }
  };

  const handleReplayOutbox = async (id: string) => {
    try {
      await pmsIntegrationApi.replayOutbox(id);
      enqueueSnackbar(t("Outbox event queued for retry.", language), { variant: "success" });
      await loadAll();
    } catch {
      enqueueSnackbar(t("Failed to replay outbox event.", language), { variant: "error" });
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
            {t("PMS Integration", language)}
          </Typography>
          <Typography variant="body2" color="text.secondary">
            {t("Inbound factory shipments, SKU/location linking, and HMAC partner delivery monitoring", language)}
          </Typography>
        </Box>
        <Button
          variant="outlined"
          startIcon={<RefreshIcon />}
          disabled={loading}
          onClick={() => void loadAll()}
        >
          {t("Refresh list", language)}
        </Button>
      </Stack>

      <Paper sx={{ borderRadius: 2 }}>
        <Tabs value={tab} onChange={(_, v: number) => setTab(v)} variant="scrollable" scrollButtons="auto">
          <Tab label={`${t("Inbound Shipments", language)} (${shipments.length})`} />
          <Tab label={`${t("Product Links", language)} (${productLinks.length})`} />
          <Tab label={`${t("Location Links", language)} (${locationLinks.length})`} />
          <Tab label={`${t("Partners & Outbox", language)} (${outbox.length})`} />
        </Tabs>

        {tab === 0 && (
          <TableContainer sx={{ p: 2 }}>
            <Table size="small">
              <TableHead>
                <TableRow>
                  <TableCell>{t("Shipment No", language)}</TableCell>
                  <TableCell>{t("Destination", language)}</TableCell>
                  <TableCell>{t("Transfer Type", language)}</TableCell>
                  <TableCell>{t("Integration State", language)}</TableCell>
                  <TableCell>{t("Discrepancy", language)}</TableCell>
                  <TableCell align="right">{t("Lines", language)}</TableCell>
                  <TableCell align="right">{t("Actions", language)}</TableCell>
                </TableRow>
              </TableHead>
              <TableBody>
                {shipments.length === 0 ? (
                  <TableRow>
                    <TableCell colSpan={7} align="center">
                      {t("No inbound factory shipments received yet.", language)}
                    </TableCell>
                  </TableRow>
                ) : (
                  shipments.map((s) => (
                    <TableRow key={s.id} hover>
                      <TableCell>
                        <Typography variant="body2" sx={{ fontWeight: 600 }}>
                          {s.externalShipmentNo}
                        </Typography>
                        <Typography variant="caption" color="text.secondary">
                          {s.factoryRef ?? "-"}
                        </Typography>
                      </TableCell>
                      <TableCell>
                        {s.storeName ? `${s.storeCode} — ${s.storeName}` : s.shipToCode}
                      </TableCell>
                      <TableCell>
                        <Chip size="small" label={s.transferType} />
                      </TableCell>
                      <TableCell>
                        <Chip size="small" color={s.status === "RECEIVED" ? "success" : "primary"} label={s.status} />
                      </TableCell>
                      <TableCell>
                        <Chip
                          size="small"
                          color={s.discrepancyFlag === "NONE" ? "default" : "warning"}
                          label={s.discrepancyFlag}
                        />
                      </TableCell>
                      <TableCell align="right">
                        {s.lineCount} ({s.unmappedLineCount})
                      </TableCell>
                      <TableCell align="right">
                        <Stack direction="row" spacing={1} sx={{ justifyContent: "flex-end" }}>
                          {s.discrepancyFlag !== "NONE" && (
                            <Button size="small" startIcon={<SyncIcon />} onClick={() => void handleRemap(s.id)}>
                              {t("Remap", language)}
                            </Button>
                          )}
                          <Button
                            size="small"
                            variant="contained"
                            startIcon={<RuleIcon />}
                            onClick={() => void openShipmentDetail(s.id)}
                          >
                            {t("Inspect / Receive", language)}
                          </Button>
                        </Stack>
                      </TableCell>
                    </TableRow>
                  ))
                )}
              </TableBody>
            </Table>
          </TableContainer>
        )}

        {tab === 1 && (
          <Box sx={{ p: 2 }}>
            <Stack direction="row" sx={{ justifyContent: "flex-end", mb: 2 }}>
              <Button variant="contained" startIcon={<AddLinkIcon />} onClick={() => setProductLinkOpen(true)}>
                {t("Add Product Link", language)}
              </Button>
            </Stack>
            <TableContainer>
              <Table size="small">
                <TableHead>
                  <TableRow>
                    <TableCell>{t("PMS Item Code", language)}</TableCell>
                    <TableCell>{t("SMS Variant", language)}</TableCell>
                    <TableCell>{t("Ratio", language)}</TableCell>
                    <TableCell>{t("Factory / Store", language)}</TableCell>
                    <TableCell>{t("Integration State", language)}</TableCell>
                    <TableCell align="right">{t("Actions", language)}</TableCell>
                  </TableRow>
                </TableHead>
                <TableBody>
                  {productLinks.map((pl) => (
                    <TableRow key={pl.id}>
                      <TableCell>
                        <Typography variant="body2" sx={{ fontWeight: 600 }}>
                          {pl.producerItemCode}
                        </Typography>
                        {pl.producerGtin && (
                          <Typography variant="caption" color="text.secondary">
                            {pl.producerGtin}
                          </Typography>
                        )}
                      </TableCell>
                      <TableCell>
                        {pl.variantSku} — {pl.variantName}
                      </TableCell>
                      <TableCell>
                        {pl.qtyNumerator}:{pl.qtyDenominator}
                      </TableCell>
                      <TableCell>
                        {(pl.producerFactoryRef ?? "*")} / {(pl.storeCode ?? "*")}
                      </TableCell>
                      <TableCell>
                        <Chip size="small" color={pl.status === "ACTIVE" ? "success" : "default"} label={pl.status} />
                      </TableCell>
                      <TableCell align="right">
                        <Button
                          size="small"
                          onClick={async () => {
                            await pmsIntegrationApi.toggleProductLink(pl.id, pl.status !== "ACTIVE");
                            await loadAll();
                          }}
                        >
                          {pl.status === "ACTIVE" ? t("Disable", language) : t("Enable", language)}
                        </Button>
                      </TableCell>
                    </TableRow>
                  ))}
                </TableBody>
              </Table>
            </TableContainer>
          </Box>
        )}

        {tab === 2 && (
          <Box sx={{ p: 2 }}>
            <Stack direction="row" sx={{ justifyContent: "flex-end", mb: 2 }}>
              <Button variant="contained" startIcon={<AddLinkIcon />} onClick={() => setLocationLinkOpen(true)}>
                {t("Add Location Link", language)}
              </Button>
            </Stack>
            <TableContainer>
              <Table size="small">
                <TableHead>
                  <TableRow>
                    <TableCell>{t("Ship-To Code", language)}</TableCell>
                    <TableCell>{t("Factory Ref", language)}</TableCell>
                    <TableCell>{t("Stores", language)}</TableCell>
                    <TableCell>{t("Integration State", language)}</TableCell>
                    <TableCell align="right">{t("Actions", language)}</TableCell>
                  </TableRow>
                </TableHead>
                <TableBody>
                  {locationLinks.map((ll) => (
                    <TableRow key={ll.id}>
                      <TableCell>{ll.shipToCode}</TableCell>
                      <TableCell>{ll.factoryRef ?? "*"}</TableCell>
                      <TableCell>
                        {ll.storeCode} — {ll.storeName}
                      </TableCell>
                      <TableCell>
                        <Chip size="small" color={ll.status === "ACTIVE" ? "success" : "default"} label={ll.status} />
                      </TableCell>
                      <TableCell align="right">
                        <Button
                          size="small"
                          onClick={async () => {
                            await pmsIntegrationApi.toggleLocationLink(ll.id, ll.status !== "ACTIVE");
                            await loadAll();
                          }}
                        >
                          {ll.status === "ACTIVE" ? t("Disable", language) : t("Enable", language)}
                        </Button>
                      </TableCell>
                    </TableRow>
                  ))}
                </TableBody>
              </Table>
            </TableContainer>
          </Box>
        )}

        {tab === 3 && (
          <Box sx={{ p: 2, display: "flex", flexDirection: "column", gap: 3 }}>
            <Stack direction="row" sx={{ justifyContent: "space-between", alignItems: "center" }}>
              <Typography variant="subtitle1" sx={{ fontWeight: 600 }}>
                {t("Registered Partners", language)}
              </Typography>
              <Button variant="contained" onClick={() => setPartnerOpen(true)}>
                {t("Configure Partner", language)}
              </Button>
            </Stack>
            <TableContainer>
              <Table size="small">
                <TableHead>
                  <TableRow>
                    <TableCell>{t("Partner Code", language)}</TableCell>
                    <TableCell>{t("Base URL", language)}</TableCell>
                    <TableCell>{t("Secret Ref", language)}</TableCell>
                    <TableCell>{t("Integration State", language)}</TableCell>
                    <TableCell align="right">{t("Actions", language)}</TableCell>
                  </TableRow>
                </TableHead>
                <TableBody>
                  {partners.map((p) => (
                    <TableRow key={p.id}>
                      <TableCell>
                        {p.code} — {p.name}
                      </TableCell>
                      <TableCell>{p.baseUrl ?? "-"}</TableCell>
                      <TableCell>{p.secretRef}</TableCell>
                      <TableCell>
                        <Chip size="small" color={p.enabled ? "success" : "default"} label={p.enabled ? t("Enabled", language) : t("Disabled", language)} />
                      </TableCell>
                      <TableCell align="right">
                        <Button
                          size="small"
                          onClick={async () => {
                            await pmsIntegrationApi.setPartnerEnabled(p.id, !p.enabled);
                            await loadAll();
                          }}
                        >
                          {p.enabled ? t("Disable", language) : t("Enable", language)}
                        </Button>
                      </TableCell>
                    </TableRow>
                  ))}
                </TableBody>
              </Table>
            </TableContainer>

            <Typography variant="subtitle1" sx={{ fontWeight: 600 }}>
              {t("Outbox Events", language)}
            </Typography>
            <TableContainer>
              <Table size="small">
                <TableHead>
                  <TableRow>
                    <TableCell>{t("Event Type", language)}</TableCell>
                    <TableCell>{t("Partner Code", language)}</TableCell>
                    <TableCell>{t("Integration State", language)}</TableCell>
                    <TableCell align="right">{t("Attempts", language)}</TableCell>
                    <TableCell>{t("Last Error", language)}</TableCell>
                    <TableCell align="right">{t("Actions", language)}</TableCell>
                  </TableRow>
                </TableHead>
                <TableBody>
                  {outbox.map((ev) => (
                    <TableRow key={ev.id}>
                      <TableCell>{ev.eventType}</TableCell>
                      <TableCell>{ev.partnerCode}</TableCell>
                      <TableCell>
                        <Chip
                          size="small"
                          color={ev.status === "SENT" ? "success" : ev.status === "DEAD" ? "error" : "warning"}
                          label={ev.status}
                        />
                      </TableCell>
                      <TableCell align="right">{ev.attempts}</TableCell>
                      <TableCell>{ev.lastError ?? "-"}</TableCell>
                      <TableCell align="right">
                        {(ev.status === "FAILED" || ev.status === "DEAD") && (
                          <Button size="small" startIcon={<ReplayIcon />} onClick={() => void handleReplayOutbox(ev.id)}>
                            {t("Replay", language)}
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
      </Paper>

      {/* Inspect & Receive Shipment Dialog */}
      <Dialog open={Boolean(selectedDetail)} onClose={() => setSelectedDetail(null)} maxWidth="md" fullWidth>
        <DialogTitle>
          {t("Inbound Shipment Receipt", language)} — {selectedDetail?.summary.externalShipmentNo}
        </DialogTitle>
        <DialogContent dividers>
          {selectedDetail && (
            <Stack spacing={2}>
              {selectedDetail.summary.discrepancyFlag !== "NONE" && (
                <Alert severity="warning">
                  {t("Discrepancy", language)}: {selectedDetail.summary.discrepancyFlag}
                </Alert>
              )}
              {selectedDetail.summary.transferType === "INTERCOMPANY" && (
                <FormControlLabel
                  control={
                    <Checkbox checked={intercompanyAck} onChange={(e) => setIntercompanyAck(e.target.checked)} />
                  }
                  label={t("Acknowledge intercompany transfer legal entity ownership change", language)}
                />
              )}
              <Table size="small">
                <TableHead>
                  <TableRow>
                    <TableCell>{t("PMS Item Code", language)}</TableCell>
                    <TableCell>{t("SMS Variant", language)}</TableCell>
                    <TableCell>{t("Expected", language)}</TableCell>
                    <TableCell>{t("Receive Qty", language)}</TableCell>
                    <TableCell>{t("Reject Qty", language)}</TableCell>
                  </TableRow>
                </TableHead>
                <TableBody>
                  {selectedDetail.lines.map((line) => {
                    const entry = receiveLines[line.id];
                    return (
                      <TableRow key={line.id}>
                        <TableCell>
                          <Typography variant="body2">{line.pmsItemCode}</Typography>
                          <Typography variant="caption" color="text.secondary">
                            {line.lotNo ?? "-"} {line.palletCode ? `/ ${line.palletCode}` : ""}
                          </Typography>
                        </TableCell>
                        <TableCell>
                          {line.variantSku ? `${line.variantSku} — ${line.variantName}` : line.status}
                        </TableCell>
                        <TableCell>{line.qtyExpected - line.qtyReceived - line.qtyRejected}</TableCell>
                        <TableCell>
                          <TextField
                            type="number"
                            size="small"
                            aria-label={t("Receive Qty", language)}
                            value={entry?.qtyReceived ?? 0}
                            onChange={(e) =>
                              setReceiveLines((prev) => ({
                                ...prev,
                                [line.id]: {
                                  ...(prev[line.id] ?? { lineId: line.id, qtyReceived: 0, qtyRejected: 0 }),
                                  qtyReceived: Math.max(0, Number(e.target.value) || 0),
                                },
                              }))
                            }
                            sx={{ width: 90 }}
                          />
                        </TableCell>
                        <TableCell>
                          <TextField
                            type="number"
                            size="small"
                            aria-label={t("Reject Qty", language)}
                            value={entry?.qtyRejected ?? 0}
                            onChange={(e) =>
                              setReceiveLines((prev) => ({
                                ...prev,
                                [line.id]: {
                                  ...(prev[line.id] ?? { lineId: line.id, qtyReceived: 0, qtyRejected: 0 }),
                                  qtyRejected: Math.max(0, Number(e.target.value) || 0),
                                },
                              }))
                            }
                            sx={{ width: 90 }}
                          />
                        </TableCell>
                      </TableRow>
                    );
                  })}
                </TableBody>
              </Table>
              <TextField
                label={t("Receipt Notes", language)}
                value={receiveNotes}
                onChange={(e) => setReceiveNotes(e.target.value)}
                fullWidth
              />
            </Stack>
          )}
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setSelectedDetail(null)}>{t("Cancel", language)}</Button>
          {selectedDetail && selectedDetail.summary.status !== "RECEIVED" && selectedDetail.summary.status !== "REJECTED" && (
            <Button variant="contained" disabled={submitting} onClick={() => void handleConfirmReceive()}>
              {t("Confirm Goods Receipt", language)}
            </Button>
          )}
        </DialogActions>
      </Dialog>

      {/* Add Product Link Dialog */}
      <Dialog open={productLinkOpen} onClose={() => setProductLinkOpen(false)} maxWidth="sm" fullWidth>
        <DialogTitle>{t("Add Product Link", language)}</DialogTitle>
        <DialogContent dividers>
          <Stack spacing={2} sx={{ mt: 1 }}>
            <TextField
              label={t("PMS Item Code", language)}
              value={pmsItemCode}
              onChange={(e) => setPmsItemCode(e.target.value)}
              required
              fullWidth
            />
            <TextField
              label={t("Factory Ref", language)}
              value={pmsFactoryRef}
              onChange={(e) => setPmsFactoryRef(e.target.value)}
              fullWidth
            />
            <TextField
              label={t("Search SMS Product", language)}
              value={productQuery}
              onChange={(e) => void handleSearchProducts(e.target.value)}
              fullWidth
            />
            {productResults.length > 0 && (
              <TextField
                select
                label={t("Products", language)}
                defaultValue={productResults[0].id}
                onChange={(e) => void handleSelectProduct(e.target.value)}
                fullWidth
              >
                {productResults.map((pr) => (
                  <MenuItem key={pr.id} value={pr.id}>
                    {pr.name}
                  </MenuItem>
                ))}
              </TextField>
            )}
            <TextField
              select
              label={t("SMS Variant", language)}
              value={selectedVariantId}
              onChange={(e) => setSelectedVariantId(e.target.value)}
              fullWidth
            >
              {variantOptions.map((v) => (
                <MenuItem key={v.id} value={v.id}>
                  {v.sku} — {v.variantName}
                </MenuItem>
              ))}
            </TextField>
            <TextField
              select
              label={t("Target Store (Optional)", language)}
              value={linkStoreId}
              onChange={(e) => setLinkStoreId(e.target.value)}
              fullWidth
            >
              <MenuItem value="">*</MenuItem>
              {stores.map((st) => (
                <MenuItem key={st.id} value={st.id}>
                  {st.code} — {st.name}
                </MenuItem>
              ))}
            </TextField>
            <Stack direction="row" spacing={2}>
              <TextField
                type="number"
                label={t("Qty Numerator", language)}
                value={qtyNumerator}
                onChange={(e) => setQtyNumerator(e.target.value)}
                fullWidth
              />
              <TextField
                type="number"
                label={t("Qty Denominator", language)}
                value={qtyDenominator}
                onChange={(e) => setQtyDenominator(e.target.value)}
                fullWidth
              />
            </Stack>
            <FormControlLabel
              control={<Checkbox checked={serialRequired} onChange={(e) => setSerialRequired(e.target.checked)} />}
              label={t("Require Serial Tracking on Receipt", language)}
            />
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setProductLinkOpen(false)}>{t("Cancel", language)}</Button>
          <Button variant="contained" onClick={() => void handleCreateProductLink()}>
            {t("Save", language)}
          </Button>
        </DialogActions>
      </Dialog>

      {/* Add Location Link Dialog */}
      <Dialog open={locationLinkOpen} onClose={() => setLocationLinkOpen(false)} maxWidth="sm" fullWidth>
        <DialogTitle>{t("Add Location Link", language)}</DialogTitle>
        <DialogContent dividers>
          <Stack spacing={2} sx={{ mt: 1 }}>
            <TextField
              label={t("Ship-To Code", language)}
              value={shipToCode}
              onChange={(e) => setShipToCode(e.target.value)}
              required
              fullWidth
            />
            <TextField
              label={t("Factory Ref", language)}
              value={locFactoryRef}
              onChange={(e) => setLocFactoryRef(e.target.value)}
              fullWidth
            />
            <TextField
              select
              label={t("Stores", language)}
              value={locStoreId}
              onChange={(e) => setLocStoreId(e.target.value)}
              fullWidth
            >
              {stores.map((st) => (
                <MenuItem key={st.id} value={st.id}>
                  {st.code} — {st.name}
                </MenuItem>
              ))}
            </TextField>
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setLocationLinkOpen(false)}>{t("Cancel", language)}</Button>
          <Button variant="contained" onClick={() => void handleCreateLocationLink()}>
            {t("Save", language)}
          </Button>
        </DialogActions>
      </Dialog>

      {/* Configure Partner Dialog */}
      <Dialog open={partnerOpen} onClose={() => setPartnerOpen(false)} maxWidth="sm" fullWidth>
        <DialogTitle>{t("Configure Partner", language)}</DialogTitle>
        <DialogContent dividers>
          <Stack spacing={2} sx={{ mt: 1 }}>
            <TextField label={t("Partner Code", language)} value={partnerCode} onChange={(e) => setPartnerCode(e.target.value)} fullWidth />
            <TextField label={t("Partner Name", language)} value={partnerName} onChange={(e) => setPartnerName(e.target.value)} fullWidth />
            <TextField label={t("Base URL", language)} value={partnerBaseUrl} onChange={(e) => setPartnerBaseUrl(e.target.value)} fullWidth />
            <TextField label={t("Secret Ref", language)} value={partnerSecretRef} onChange={(e) => setPartnerSecretRef(e.target.value)} fullWidth />
            <FormControlLabel
              control={<Checkbox checked={partnerEnabled} onChange={(e) => setPartnerEnabled(e.target.checked)} />}
              label={t("Enabled", language)}
            />
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setPartnerOpen(false)}>{t("Cancel", language)}</Button>
          <Button variant="contained" onClick={() => void handleSavePartner()}>
            {t("Save", language)}
          </Button>
        </DialogActions>
      </Dialog>
    </Box>
  );
}
