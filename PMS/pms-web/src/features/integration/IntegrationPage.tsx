import { useState } from "react";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import {
  Alert, Box, Button, Checkbox, Chip, Dialog, DialogActions, DialogContent,
  DialogTitle, FormControlLabel, MenuItem, Paper, Stack, Tab, Table,
  TableBody, TableCell, TableContainer, TableHead, TableRow, Tabs, TextField, Typography,
} from "@mui/material";
import { useAuthStore } from "../../store/authStore";
import { integrationApi } from "./api";
import { useIntegrationPartners, useOutboxEvents, useShipmentReconciliations } from "./hooks";
import type { ShipmentReconciliation } from "./types";

const errMsg = (e: unknown) =>
  (e as { response?: { data?: { message?: string } } } | null)?.response?.data?.message ?? "Operation failed";

function chipColor(status: string): "success" | "warning" | "error" | "info" | "default" {
  switch (status) {
    case "SENT":
    case "MATCHED":
    case "RESOLVED":
      return "success";
    case "FAILED":
    case "DEAD":
    case "ENTITY_MISMATCH":
      return "error";
    case "VARIANCE_OPEN":
      return "warning";
    case "PENDING":
    case "AWAITING_RECEIPT":
      return "info";
    default:
      return "default";
  }
}

export default function IntegrationPage() {
  const canManage = useAuthStore((s) => s.hasOrgWide("INTEG_MANAGE"));
  const qc = useQueryClient();

  const [tab, setTab] = useState<"partners" | "outbox" | "reconciliations">("partners");
  const [outboxStatus, setOutboxStatus] = useState("");
  const [reconStatus, setReconStatus] = useState("");
  const [error, setError] = useState<string | null>(null);

  const [partnerOpen, setPartnerOpen] = useState(false);
  const [code, setCode] = useState("");
  const [type, setType] = useState("RETAIL_ERP");
  const [baseUrl, setBaseUrl] = useState("");
  const [secretRef, setSecretRef] = useState("");
  const [enabled, setEnabled] = useState(false);

  const [resolving, setResolving] = useState<ShipmentReconciliation | null>(null);
  const [resolutionNote, setResolutionNote] = useState("");

  const partners = useIntegrationPartners();
  const outbox = useOutboxEvents(outboxStatus);
  const reconciliations = useShipmentReconciliations(reconStatus);

  const createPartner = useMutation({
    mutationFn: () => integrationApi.createPartner({
      code: code.trim(),
      type: type.trim(),
      baseUrl: baseUrl.trim() || undefined,
      enabled,
      authMode: "HMAC_SHA256",
      secretRef: secretRef.trim() || undefined,
      supportedVersions: "v1",
    }),
    onSuccess: () => {
      setPartnerOpen(false);
      setCode("");
      setBaseUrl("");
      setSecretRef("");
      setError(null);
      void qc.invalidateQueries({ queryKey: ["integration-partners"] });
    },
    onError: (e) => setError(errMsg(e)),
  });

  const replayOutbox = useMutation({
    mutationFn: (id: string) => integrationApi.replayOutbox(id),
    onSuccess: () => {
      setError(null);
      void qc.invalidateQueries({ queryKey: ["integration-outbox"] });
    },
    onError: (e) => setError(errMsg(e)),
  });

  const resolveRecon = useMutation({
    mutationFn: () => integrationApi.resolveReconciliation(resolving!.id, resolutionNote.trim()),
    onSuccess: () => {
      setResolving(null);
      setResolutionNote("");
      setError(null);
      void qc.invalidateQueries({ queryKey: ["integration-reconciliations"] });
    },
    onError: (e) => setError(errMsg(e)),
  });

  return (
    <Box>
      <Stack direction="row" sx={{ alignItems: "center", justifyContent: "space-between", mb: 2 }}>
        <Typography variant="h5">Partner integration</Typography>
        {canManage && tab === "partners" && (
          <Button variant="contained" onClick={() => setPartnerOpen(true)}>Add partner</Button>
        )}
      </Stack>

      {error && <Alert severity="error" sx={{ mb: 2 }}>{error}</Alert>}

      <Tabs value={tab} onChange={(_, v) => setTab(v as typeof tab)} sx={{ mb: 2, borderBottom: 1, borderColor: "divider" }}>
        <Tab value="partners" label="Partners" />
        <Tab value="outbox" label="Outbox & dead-letter" />
        <Tab value="reconciliations" label="Shipment reconciliations" />
      </Tabs>

      {tab === "partners" && (
        <TableContainer component={Paper}>
          <Table size="small">
            <TableHead>
              <TableRow>
                <TableCell>Code</TableCell>
                <TableCell>Type</TableCell>
                <TableCell>Base URL</TableCell>
                <TableCell>Secret ref</TableCell>
                <TableCell>Status</TableCell>
              </TableRow>
            </TableHead>
            <TableBody>
              {(partners.data ?? []).map((p) => (
                <TableRow key={p.id}>
                  <TableCell>{p.code}</TableCell>
                  <TableCell>{p.type}</TableCell>
                  <TableCell>{p.baseUrl ?? "–"}</TableCell>
                  <TableCell>
                    {p.secretRef ?? "–"} {p.secretRef ? `(${p.secretConfigured ? "configured" : "missing"})` : ""}
                  </TableCell>
                  <TableCell>
                    <Chip size="small" color={p.enabled ? "success" : "default"} label={p.enabled ? "ENABLED" : "DISABLED"} />
                  </TableCell>
                </TableRow>
              ))}
              {partners.data?.length === 0 && (
                <TableRow><TableCell colSpan={5}>No integration partners configured (PMS standalone mode).</TableCell></TableRow>
              )}
            </TableBody>
          </Table>
        </TableContainer>
      )}

      {tab === "outbox" && (
        <Box>
          <TextField
            select
            size="small"
            label="Outbox status"
            value={outboxStatus}
            onChange={(e) => setOutboxStatus(e.target.value)}
            sx={{ minWidth: 180, mb: 2 }}
          >
            <MenuItem value="">All statuses</MenuItem>
            {["PENDING", "FAILED", "DEAD", "SENT"].map((s) => <MenuItem key={s} value={s}>{s}</MenuItem>)}
          </TextField>
          <TableContainer component={Paper}>
            <Table size="small">
              <TableHead>
                <TableRow>
                  <TableCell>Event</TableCell>
                  <TableCell>Partner</TableCell>
                  <TableCell>Status</TableCell>
                  <TableCell align="right">Attempts</TableCell>
                  <TableCell>Last error</TableCell>
                  <TableCell>Action</TableCell>
                </TableRow>
              </TableHead>
              <TableBody>
                {(outbox.data ?? []).map((o) => (
                  <TableRow key={o.id}>
                    <TableCell>{o.eventType} v{o.eventVersion}</TableCell>
                    <TableCell>{o.partnerCode ?? "Unrouted"}</TableCell>
                    <TableCell><Chip size="small" color={chipColor(o.status)} label={o.status} /></TableCell>
                    <TableCell align="right">{o.attempts}</TableCell>
                    <TableCell>{o.lastError ?? "–"}</TableCell>
                    <TableCell>
                      {canManage && (o.status === "FAILED" || o.status === "DEAD") && (
                        <Button size="small" onClick={() => replayOutbox.mutate(o.id)}>Replay</Button>
                      )}
                    </TableCell>
                  </TableRow>
                ))}
                {outbox.data?.length === 0 && (
                  <TableRow><TableCell colSpan={6}>No outbox events found.</TableCell></TableRow>
                )}
              </TableBody>
            </Table>
          </TableContainer>
        </Box>
      )}

      {tab === "reconciliations" && (
        <Box>
          <TextField
            select
            size="small"
            label="Reconciliation status"
            value={reconStatus}
            onChange={(e) => setReconStatus(e.target.value)}
            sx={{ minWidth: 200, mb: 2 }}
          >
            <MenuItem value="">All statuses</MenuItem>
            {["AWAITING_RECEIPT", "MATCHED", "VARIANCE_OPEN", "ENTITY_MISMATCH", "RESOLVED"].map((s) => (
              <MenuItem key={s} value={s}>{s}</MenuItem>
            ))}
          </TextField>
          <TableContainer component={Paper}>
            <Table size="small">
              <TableHead>
                <TableRow>
                  <TableCell>Shipment</TableCell>
                  <TableCell>Partner</TableCell>
                  <TableCell>External receipt</TableCell>
                  <TableCell>Status</TableCell>
                  <TableCell>Note</TableCell>
                  <TableCell>Action</TableCell>
                </TableRow>
              </TableHead>
              <TableBody>
                {(reconciliations.data ?? []).map((r) => (
                  <TableRow key={r.id}>
                    <TableCell>{r.shipmentNo ?? r.shipmentId}</TableCell>
                    <TableCell>{r.partnerCode ?? "–"}</TableCell>
                    <TableCell>{r.externalReceiptNo ?? "–"}</TableCell>
                    <TableCell><Chip size="small" color={chipColor(r.status)} label={r.status} /></TableCell>
                    <TableCell>{r.resolutionNote ?? "–"}</TableCell>
                    <TableCell>
                      {canManage && (r.status === "VARIANCE_OPEN" || r.status === "ENTITY_MISMATCH") && (
                        <Button size="small" onClick={() => setResolving(r)}>Resolve</Button>
                      )}
                    </TableCell>
                  </TableRow>
                ))}
                {reconciliations.data?.length === 0 && (
                  <TableRow><TableCell colSpan={6}>No shipment reconciliations found.</TableCell></TableRow>
                )}
              </TableBody>
            </Table>
          </TableContainer>
        </Box>
      )}

      <Dialog open={partnerOpen} onClose={() => setPartnerOpen(false)} maxWidth="xs" fullWidth>
        <DialogTitle>Add integration partner</DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ mt: 1 }}>
            <TextField size="small" label="Code" value={code} onChange={(e) => setCode(e.target.value)} />
            <TextField size="small" label="Type" value={type} onChange={(e) => setType(e.target.value)} />
            <TextField size="small" label="Base URL" value={baseUrl} onChange={(e) => setBaseUrl(e.target.value)} />
            <TextField size="small" label="Secret ref" value={secretRef} onChange={(e) => setSecretRef(e.target.value)} />
            <FormControlLabel
              control={<Checkbox checked={enabled} onChange={(e) => setEnabled(e.target.checked)} />}
              label="Enabled"
            />
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setPartnerOpen(false)}>Cancel</Button>
          <Button variant="contained" disabled={!code.trim() || createPartner.isPending} onClick={() => createPartner.mutate()}>
            Save partner
          </Button>
        </DialogActions>
      </Dialog>

      <Dialog open={!!resolving} onClose={() => setResolving(null)} maxWidth="sm" fullWidth>
        <DialogTitle>Resolve reconciliation {resolving?.shipmentNo}</DialogTitle>
        <DialogContent>
          <TextField
            autoFocus
            fullWidth
            size="small"
            label="Resolution note"
            value={resolutionNote}
            onChange={(e) => setResolutionNote(e.target.value)}
            sx={{ mt: 1 }}
          />
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setResolving(null)}>Cancel</Button>
          <Button
            variant="contained"
            disabled={!resolutionNote.trim() || resolveRecon.isPending}
            onClick={() => resolveRecon.mutate()}
          >
            Confirm resolve
          </Button>
        </DialogActions>
      </Dialog>
    </Box>
  );
}
