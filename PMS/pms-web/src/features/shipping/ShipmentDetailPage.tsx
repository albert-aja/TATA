import { useRef, useState } from "react";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { Link as RouterLink, useParams } from "react-router-dom";
import {
  Alert, Box, Button, Chip, Dialog, DialogActions, DialogContent, DialogTitle,
  Link, Paper, Stack, Table, TableBody, TableCell, TableContainer,
  TableHead, TableRow, TextField, Typography,
} from "@mui/material";
import PageSkeleton from "../../components/PageSkeleton";
import { useAuthStore } from "../../store/authStore";
import { shippingApi } from "./api";
import { shipmentStatusColor, useShipmentDetail } from "./hooks";

const errMsg = (e: unknown) =>
  (e as { response?: { data?: { message?: string } } } | null)?.response?.data?.message ?? "Action failed";

export default function ShipmentDetailPage() {
  const { id = "" } = useParams();
  const canManage = useAuthStore((s) => s.hasPermission("SHIP_MANAGE"));
  const canDispatch = useAuthStore((s) => s.hasPermission("SHIP_DISPATCH"));
  const canIntercompany = useAuthStore((s) => s.hasPermission("SHIP_INTERCOMPANY"));
  const qc = useQueryClient();

  const detail = useShipmentDetail(id);
  const [error, setError] = useState<string | null>(null);
  const dispatchKey = useRef(crypto.randomUUID());
  const receiptKey = useRef(crypto.randomUUID());

  const [loadOpen, setLoadOpen] = useState(false);
  const [carrierRef, setCarrierRef] = useState("");
  const [vehicleRef, setVehicleRef] = useState("");

  const [ackOpen, setAckOpen] = useState(false);
  const [ackNote, setAckNote] = useState("");

  const invalidate = () => {
    void qc.invalidateQueries({ queryKey: ["shipment", id] });
    void qc.invalidateQueries({ queryKey: ["shipments"] });
  };

  const pick = useMutation({
    mutationFn: () => shippingApi.pick(id),
    onSuccess: () => { setError(null); invalidate(); },
    onError: (e) => setError(errMsg(e)),
  });

  const stage = useMutation({
    mutationFn: () => shippingApi.stage(id),
    onSuccess: () => { setError(null); invalidate(); },
    onError: (e) => setError(errMsg(e)),
  });

  const load = useMutation({
    mutationFn: () => shippingApi.load(id, {
      carrierRef: carrierRef.trim() || undefined,
      vehicleRef: vehicleRef.trim() || undefined,
    }),
    onSuccess: () => { setLoadOpen(false); setError(null); invalidate(); },
    onError: (e) => setError(errMsg(e)),
  });

  const dispatch = useMutation({
    mutationFn: () => shippingApi.dispatch(id, dispatchKey.current),
    onSuccess: () => { dispatchKey.current = crypto.randomUUID(); setError(null); invalidate(); },
    onError: (e) => setError(errMsg(e)),
  });

  const ackIntercompany = useMutation({
    mutationFn: () => shippingApi.acknowledgeIntercompany(id, ackNote.trim() || undefined),
    onSuccess: () => { setAckOpen(false); setAckNote(""); setError(null); invalidate(); },
    onError: (e) => setError(errMsg(e)),
  });

  const confirmFullReceipt = useMutation({
    mutationFn: () => {
      const lines = (detail.data?.lines ?? [])
        .map((l) => ({
          lineId: l.id,
          receivedQtyBase: Math.max(0, l.qtyBase - l.receivedQtyBase),
          serials: l.serials,
        }))
        .filter((l) => l.receivedQtyBase > 0);
      return shippingApi.confirmReceipt(id, lines, receiptKey.current);
    },
    onSuccess: () => { receiptKey.current = crypto.randomUUID(); setError(null); invalidate(); },
    onError: (e) => setError(errMsg(e)),
  });

  const close = useMutation({
    mutationFn: () => shippingApi.close(id),
    onSuccess: () => { setError(null); invalidate(); },
    onError: (e) => setError(errMsg(e)),
  });

  const cancel = useMutation({
    mutationFn: () => shippingApi.cancel(id),
    onSuccess: () => { setError(null); invalidate(); },
    onError: (e) => setError(errMsg(e)),
  });

  if (detail.isLoading) return <PageSkeleton />;
  if (detail.isError || !detail.data) {
    return (
      <Box>
        <Alert severity="warning">Could not load shipment.</Alert>
        <Link component={RouterLink} to="/shipping/shipments">Back to shipments</Link>
      </Box>
    );
  }

  const s = detail.data;
  const mayDispatch = canDispatch && (s.transferType !== "INTERCOMPANY" || canIntercompany);

  return (
    <Box>
      <Link component={RouterLink} to="/shipping/shipments">← Shipments</Link>

      <Stack direction="row" sx={{ alignItems: "center", justifyContent: "space-between", mt: 1, mb: 2, flexWrap: "wrap", gap: 1 }}>
        <Stack direction="row" spacing={1.5} sx={{ alignItems: "center" }}>
          <Typography variant="h5">{s.no}</Typography>
          <Chip label={s.status} color={shipmentStatusColor(s.status)} />
          <Chip size="small" variant="outlined" label={s.transferType} />
        </Stack>
        <Stack direction="row" spacing={1}>
          {canManage && s.status === "DRAFT" && (
            <Button variant="contained" disabled={pick.isPending} onClick={() => pick.mutate()}>Pick</Button>
          )}
          {canManage && s.status === "PICKED" && (
            <Button variant="contained" disabled={stage.isPending} onClick={() => stage.mutate()}>Stage</Button>
          )}
          {canManage && s.status === "STAGED" && (
            <Button variant="contained" onClick={() => setLoadOpen(true)}>Load</Button>
          )}
          {mayDispatch && s.status === "LOADED" && (
            <Button variant="contained" color="success" disabled={dispatch.isPending} onClick={() => dispatch.mutate()}>
              Dispatch
            </Button>
          )}
          {canIntercompany && s.transferType === "INTERCOMPANY" && !s.intercompanyAckAt &&
            (s.status === "DISPATCHED" || s.status === "RECEIVED_PARTIAL" || s.status === "RECEIVED_FULL") && (
            <Button variant="outlined" onClick={() => setAckOpen(true)}>Acknowledge intercompany</Button>
          )}
          {canDispatch && (s.status === "DISPATCHED" || s.status === "RECEIVED_PARTIAL") && (
            <Button variant="contained" disabled={confirmFullReceipt.isPending} onClick={() => confirmFullReceipt.mutate()}>
              Confirm receipt
            </Button>
          )}
          {canDispatch && (s.status === "RECEIVED_FULL" || s.status === "RECEIVED_PARTIAL") && (
            <Button variant="outlined" color="success" disabled={close.isPending} onClick={() => close.mutate()}>
              Close
            </Button>
          )}
          {canManage && ["DRAFT", "PICKED", "STAGED", "LOADED"].includes(s.status) && (
            <Button color="error" disabled={cancel.isPending} onClick={() => cancel.mutate()}>Cancel</Button>
          )}
        </Stack>
      </Stack>

      {error && <Alert severity="error" sx={{ mb: 2 }}>{error}</Alert>}

      <Paper sx={{ p: 2, mb: 3 }}>
        <Stack direction="row" spacing={4} sx={{ flexWrap: "wrap" }}>
          <Box>
            <Typography variant="caption" color="text.secondary">Ship-to party</Typography>
            <Typography variant="body1">{s.shipToCode} — {s.shipToName} ({s.shipToType})</Typography>
          </Box>
          <Box>
            <Typography variant="caption" color="text.secondary">Legal entities</Typography>
            <Typography variant="body1">{s.fromLegalEntityRef} → {s.toLegalEntityRef ?? "External"}</Typography>
          </Box>
          {s.carrierRef && (
            <Box>
              <Typography variant="caption" color="text.secondary">Carrier / Vehicle</Typography>
              <Typography variant="body1">{s.carrierRef}{s.vehicleRef ? ` (${s.vehicleRef})` : ""}</Typography>
            </Box>
          )}
          {s.dispatchedAt && (
            <Box>
              <Typography variant="caption" color="text.secondary">Dispatched</Typography>
              <Typography variant="body1">{new Date(s.dispatchedAt).toLocaleString()}</Typography>
            </Box>
          )}
          {s.intercompanyAckAt && (
            <Box>
              <Typography variant="caption" color="text.secondary">Intercompany ack</Typography>
              <Typography variant="body1">{new Date(s.intercompanyAckAt).toLocaleString()}</Typography>
            </Box>
          )}
        </Stack>
      </Paper>

      {s.pallets.length > 0 && (
        <>
          <Typography variant="h6" sx={{ mb: 1 }}>Attached Pallets</Typography>
          <TableContainer component={Paper} sx={{ mb: 3 }}>
            <Table size="small">
              <TableHead><TableRow><TableCell>SSCC / Code</TableCell><TableCell>Pallet status</TableCell><TableCell>Loaded at</TableCell></TableRow></TableHead>
              <TableBody>
                {s.pallets.map((p) => (
                  <TableRow key={p.id}>
                    <TableCell>{p.palletCode}</TableCell>
                    <TableCell>{p.palletStatus}</TableCell>
                    <TableCell>{p.loadedAt ? new Date(p.loadedAt).toLocaleString() : "–"}</TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          </TableContainer>
        </>
      )}

      <Typography variant="h6" sx={{ mb: 1 }}>Shipment Lines</Typography>
      <TableContainer component={Paper}>
        <Table size="small">
          <TableHead>
            <TableRow>
              <TableCell>#</TableCell>
              <TableCell>Item</TableCell>
              <TableCell>Class</TableCell>
              <TableCell>Lot</TableCell>
              <TableCell align="right">Qty</TableCell>
              <TableCell align="right">Received (base)</TableCell>
              <TableCell>Serials</TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {s.lines.map((l) => (
              <TableRow key={l.id}>
                <TableCell>{l.lineNo}</TableCell>
                <TableCell>{l.itemCode} — {l.itemName}</TableCell>
                <TableCell>{l.inventoryClass}</TableCell>
                <TableCell>{l.lotNo ?? "–"}</TableCell>
                <TableCell align="right">{l.qty} {l.uom} ({l.qtyBase} {l.baseUom})</TableCell>
                <TableCell align="right">{l.receivedQtyBase} / {l.qtyBase}</TableCell>
                <TableCell>{l.serials.length > 0 ? l.serials.join(", ") : "–"}</TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      </TableContainer>

      <Dialog open={loadOpen} onClose={() => setLoadOpen(false)} fullWidth maxWidth="xs">
        <DialogTitle>Load shipment</DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ mt: 1 }}>
            <TextField label="Carrier reference" value={carrierRef} onChange={(e) => setCarrierRef(e.target.value)} />
            <TextField label="Vehicle / plate" value={vehicleRef} onChange={(e) => setVehicleRef(e.target.value)} />
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setLoadOpen(false)}>Cancel</Button>
          <Button variant="contained" disabled={load.isPending} onClick={() => load.mutate()}>Confirm load</Button>
        </DialogActions>
      </Dialog>

      <Dialog open={ackOpen} onClose={() => setAckOpen(false)} fullWidth maxWidth="xs">
        <DialogTitle>Acknowledge intercompany transfer</DialogTitle>
        <DialogContent>
          <TextField fullWidth label="Acknowledgement note" value={ackNote}
            onChange={(e) => setAckNote(e.target.value)} sx={{ mt: 1 }} />
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setAckOpen(false)}>Cancel</Button>
          <Button variant="contained" disabled={ackIntercompany.isPending} onClick={() => ackIntercompany.mutate()}>
            Acknowledge
          </Button>
        </DialogActions>
      </Dialog>
    </Box>
  );
}
