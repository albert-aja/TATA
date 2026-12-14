import { useRef, useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Link as RouterLink, useNavigate } from "react-router-dom";
import {
  Alert, Box, Button, Chip, Dialog, DialogActions, DialogContent, DialogTitle,
  Link, MenuItem, Paper, Stack, Table, TableBody, TableCell, TableContainer,
  TableHead, TableRow, TextField, Typography,
} from "@mui/material";
import { useAuthStore } from "../../store/authStore";
import { itemsApi } from "../items/api";
import { orgApi } from "../org/api";
import { palletsApi } from "../pallets/api";
import { shippingApi } from "./api";
import { shipmentStatusColor, useShipToParties, useShipments } from "./hooks";
import type { ShipmentStatus, TransferType } from "./types";

const errMsg = (e: unknown) =>
  (e as { response?: { data?: { message?: string } } } | null)?.response?.data?.message ?? "Operation failed";

export default function ShipmentListPage() {
  const canManage = useAuthStore((s) => s.hasPermission("SHIP_MANAGE"));
  const navigate = useNavigate();
  const qc = useQueryClient();

  const [factoryId, setFactoryId] = useState("");
  const [statusFilter, setStatusFilter] = useState<ShipmentStatus | "">("");
  const [typeFilter, setTypeFilter] = useState<TransferType | "">("");
  const [error, setError] = useState<string | null>(null);

  const [createOpen, setCreateOpen] = useState(false);
  const [whId, setWhId] = useState("");
  const [partyId, setPartyId] = useState("");
  const [palletId, setPalletId] = useState("");
  const [itemId, setItemId] = useState("");
  const [qty, setQty] = useState("1");
  const [uom, setUom] = useState("PCS");
  const createKey = useRef(crypto.randomUUID());

  const factories = useQuery({ queryKey: ["factories"], queryFn: orgApi.factories });
  const warehouses = useQuery({ queryKey: ["all-warehouses"], queryFn: orgApi.warehouses, enabled: createOpen });
  const parties = useShipToParties({ activeOnly: true });
  const closedPallets = useQuery({
    queryKey: ["closed-pallets", whId],
    queryFn: () => palletsApi.pallets({ warehouseId: whId || undefined, status: "CLOSED" }),
    enabled: createOpen && !!whId,
  });
  const items = useQuery({
    queryKey: ["fg-items-for-ship"],
    queryFn: () => itemsApi.list({ status: "ACTIVE" }),
    enabled: createOpen,
  });

  const list = useShipments({
    factoryId: factoryId || undefined,
    status: statusFilter || undefined,
    transferType: typeFilter || undefined,
  });

  const create = useMutation({
    mutationFn: () => {
      const selectedItem = items.data?.find((i) => i.id === itemId);
      return shippingApi.createShipment({
        warehouseId: whId || warehouses.data?.[0]?.id || "",
        shipToPartyId: partyId,
        palletIds: palletId ? [palletId] : undefined,
        lines: itemId
          ? [{ itemId, qty: Number(qty) || 1, uom: selectedItem?.baseUom ?? uom, inventoryClass: "FG" }]
          : undefined,
      }, createKey.current);
    },
    onSuccess: (detail) => {
      createKey.current = crypto.randomUUID();
      setCreateOpen(false);
      setError(null);
      void qc.invalidateQueries({ queryKey: ["shipments"] });
      navigate(`/shipping/shipments/${detail.id}`);
    },
    onError: (e) => setError(errMsg(e)),
  });

  return (
    <Box>
      <Stack direction="row" sx={{ alignItems: "center", justifyContent: "space-between", mb: 2 }}>
        <Typography variant="h5">Shipments</Typography>
        {canManage && <Button variant="contained" onClick={() => setCreateOpen(true)}>New shipment</Button>}
      </Stack>

      {error && <Alert severity="error" sx={{ mb: 2 }}>{error}</Alert>}

      <Stack direction="row" spacing={2} sx={{ mb: 2, flexWrap: "wrap" }}>
        <TextField select size="small" label="Factory" value={factoryId} onChange={(e) => setFactoryId(e.target.value)} sx={{ minWidth: 200 }}>
          <MenuItem value="">All factories</MenuItem>
          {(factories.data ?? []).map((f) => <MenuItem key={f.id} value={f.id}>{f.code} – {f.name}</MenuItem>)}
        </TextField>
        <TextField select size="small" label="Transfer type" value={typeFilter}
          onChange={(e) => setTypeFilter(e.target.value as TransferType | "")} sx={{ minWidth: 190 }}>
          <MenuItem value="">All transfer types</MenuItem>
          <MenuItem value="INTERNAL_SAME_ENTITY">INTERNAL_SAME_ENTITY</MenuItem>
          <MenuItem value="INTERCOMPANY">INTERCOMPANY</MenuItem>
          <MenuItem value="EXTERNAL_SALE">EXTERNAL_SALE</MenuItem>
        </TextField>
        <TextField select size="small" label="Status" value={statusFilter}
          onChange={(e) => setStatusFilter(e.target.value as ShipmentStatus | "")} sx={{ minWidth: 170 }}>
          <MenuItem value="">All statuses</MenuItem>
          {["DRAFT", "PICKED", "STAGED", "LOADED", "DISPATCHED", "RECEIVED_PARTIAL", "RECEIVED_FULL", "CLOSED", "CANCELLED"]
            .map((st) => <MenuItem key={st} value={st}>{st}</MenuItem>)}
        </TextField>
      </Stack>

      <TableContainer component={Paper}>
        <Table size="small">
          <TableHead>
            <TableRow>
              <TableCell>Shipment #</TableCell>
              <TableCell>Ship-to party</TableCell>
              <TableCell>Transfer type</TableCell>
              <TableCell>Legal entities</TableCell>
              <TableCell>Status</TableCell>
              <TableCell>Dispatched</TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {(list.data ?? []).map((s) => (
              <TableRow key={s.id} hover>
                <TableCell>
                  <Link component={RouterLink} to={`/shipping/shipments/${s.id}`}>{s.no}</Link>
                </TableCell>
                <TableCell>{s.shipToCode} — {s.shipToName}</TableCell>
                <TableCell>{s.transferType}</TableCell>
                <TableCell>{s.fromLegalEntityRef} → {s.toLegalEntityRef ?? "External"}</TableCell>
                <TableCell><Chip size="small" label={s.status} color={shipmentStatusColor(s.status)} /></TableCell>
                <TableCell>{s.dispatchedAt ? new Date(s.dispatchedAt).toLocaleString() : "–"}</TableCell>
              </TableRow>
            ))}
            {list.data?.length === 0 && (
              <TableRow><TableCell colSpan={6}>No shipments yet.</TableCell></TableRow>
            )}
          </TableBody>
        </Table>
      </TableContainer>

      <Dialog open={createOpen} onClose={() => setCreateOpen(false)} fullWidth maxWidth="sm">
        <DialogTitle>New shipment</DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ mt: 1 }}>
            <TextField select label="Warehouse" value={whId || warehouses.data?.[0]?.id || ""}
              onChange={(e) => { setWhId(e.target.value); setPalletId(""); }}>
              {(warehouses.data ?? []).map((w) => <MenuItem key={w.id} value={w.id}>{w.code} – {w.name}</MenuItem>)}
            </TextField>
            <TextField select label="Ship-to party" value={partyId} onChange={(e) => setPartyId(e.target.value)}>
              {(parties.data ?? []).map((p) => (
                <MenuItem key={p.id} value={p.id}>{p.code} – {p.name} ({p.type})</MenuItem>
              ))}
            </TextField>
            <TextField select label="Closed pallet (optional)" value={palletId} onChange={(e) => setPalletId(e.target.value)}>
              <MenuItem value="">None</MenuItem>
              {(closedPallets.data ?? []).map((p) => <MenuItem key={p.id} value={p.id}>{p.code}</MenuItem>)}
            </TextField>
            <TextField select label="Direct item line (optional)" value={itemId} onChange={(e) => {
              const found = items.data?.find((i) => i.id === e.target.value);
              setItemId(e.target.value);
              if (found) setUom(found.baseUom);
            }}>
              <MenuItem value="">None</MenuItem>
              {(items.data ?? []).map((i) => <MenuItem key={i.id} value={i.id}>{i.code} – {i.name}</MenuItem>)}
            </TextField>
            {itemId && (
              <TextField label={`Qty (${uom})`} type="number" value={qty} onChange={(e) => setQty(e.target.value)} />
            )}
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setCreateOpen(false)}>Cancel</Button>
          <Button variant="contained" disabled={!partyId || (!palletId && !itemId) || create.isPending}
            onClick={() => create.mutate()}>
            Create draft
          </Button>
        </DialogActions>
      </Dialog>
    </Box>
  );
}
