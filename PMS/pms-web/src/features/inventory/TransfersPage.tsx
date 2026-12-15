import { useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import {
  Alert, Box, Button, Chip, Dialog, DialogActions, DialogContent, DialogTitle,
  MenuItem, Paper, Stack, Table, TableBody, TableCell, TableContainer, TableHead,
  TableRow, TextField, Typography,
} from "@mui/material";
import { useAuthStore } from "../../store/authStore";
import { itemsApi } from "../items/api";
import { orgApi } from "../org/api";
import { inventoryApi } from "./api";
import type { InventoryClass, TransferStatus } from "./types";

const STATUSES: TransferStatus[] = ["DRAFT", "POSTED", "CANCELLED"];
const CLASSES: InventoryClass[] = ["RAW", "WIP", "FG", "PACKAGING", "REJECTED", "SCRAP"];

export default function TransfersPage() {
  const qc = useQueryClient();
  const canManage = useAuthStore((s) => s.hasPermission("INV_TRANSFER"));
  const [statusFilter, setStatusFilter] = useState<TransferStatus | "">("");
  const [whFilter, setWhFilter] = useState("");
  const [openCreate, setOpenCreate] = useState(false);
  const [fromWh, setFromWh] = useState("");
  const [toWh, setToWh] = useState("");
  const [itemId, setItemId] = useState("");
  const [invClass, setInvClass] = useState<InventoryClass>("RAW");
  const [qty, setQty] = useState("1");
  const [uom, setUom] = useState("KG");
  const [reason, setReason] = useState("");
  const [err, setErr] = useState<string | null>(null);

  const warehouses = useQuery({ queryKey: ["all-warehouses"], queryFn: orgApi.warehouses });
  const items = useQuery({ queryKey: ["all-items"], queryFn: () => itemsApi.list() });
  const list = useQuery({
    queryKey: ["transfers", statusFilter, whFilter],
    queryFn: () => inventoryApi.transfers({
      status: statusFilter || undefined,
      warehouseId: whFilter || undefined,
    }),
  });

  const whLabel = (id: string) => warehouses.data?.find((w) => w.id === id)?.code ?? id.slice(0, 8);

  const createMut = useMutation({
    mutationFn: () => inventoryApi.createTransfer({
      fromWarehouseId: fromWh,
      toWarehouseId: toWh,
      reason: reason || undefined,
      lines: [{ itemId, inventoryClass: invClass, qty: Number(qty), uom }],
    }),
    onSuccess: () => {
      setErr(null);
      setOpenCreate(false);
      void qc.invalidateQueries({ queryKey: ["transfers"] });
    },
    onError: (e: unknown) => setErr(e instanceof Error ? e.message : "Failed to create transfer"),
  });

  const postMut = useMutation({
    mutationFn: (id: string) => inventoryApi.postTransfer(id),
    onSuccess: () => void qc.invalidateQueries({ queryKey: ["transfers"] }),
    onError: (e: unknown) => setErr(e instanceof Error ? e.message : "Failed to post transfer"),
  });

  const cancelMut = useMutation({
    mutationFn: (id: string) => inventoryApi.cancelTransfer(id),
    onSuccess: () => void qc.invalidateQueries({ queryKey: ["transfers"] }),
  });

  return (
    <Box>
      <Stack direction="row" sx={{ alignItems: "center", justifyContent: "space-between", mb: 2 }}>
        <Typography variant="h5">Internal transfers</Typography>
        {canManage && (
          <Button variant="contained" onClick={() => setOpenCreate(true)}>
            New transfer
          </Button>
        )}
      </Stack>

      {err && <Alert severity="error" sx={{ mb: 2 }}>{err}</Alert>}

      <Stack direction={{ xs: "column", sm: "row" }} spacing={2} sx={{ mb: 2 }}>
        <TextField
          select
          size="small"
          label="Status"
          value={statusFilter}
          sx={{ minWidth: 180 }}
          onChange={(e) => setStatusFilter(e.target.value as TransferStatus | "")}
        >
          <MenuItem value="">All statuses</MenuItem>
          {STATUSES.map((s) => <MenuItem key={s} value={s}>{s}</MenuItem>)}
        </TextField>
        <TextField
          select
          size="small"
          label="Warehouse"
          value={whFilter}
          sx={{ minWidth: 200 }}
          onChange={(e) => setWhFilter(e.target.value)}
        >
          <MenuItem value="">All warehouses</MenuItem>
          {(warehouses.data ?? []).map((w) => <MenuItem key={w.id} value={w.id}>{w.code} – {w.name}</MenuItem>)}
        </TextField>
      </Stack>

      <TableContainer component={Paper}>
        <Table size="small">
          <TableHead>
            <TableRow>
              <TableCell>Number</TableCell>
              <TableCell>From</TableCell>
              <TableCell>To</TableCell>
              <TableCell>Reason</TableCell>
              <TableCell>Lines</TableCell>
              <TableCell>Status</TableCell>
              <TableCell align="right">Actions</TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {(list.data ?? []).map((t) => (
              <TableRow key={t.id} hover>
                <TableCell>{t.no}</TableCell>
                <TableCell>{whLabel(t.fromWarehouseId)}</TableCell>
                <TableCell>{whLabel(t.toWarehouseId)}</TableCell>
                <TableCell>{t.reason ?? "-"}</TableCell>
                <TableCell>{t.lineCount}</TableCell>
                <TableCell>
                  <Chip
                    size="small"
                    color={t.status === "POSTED" ? "success" : t.status === "CANCELLED" ? "default" : "warning"}
                    label={t.status}
                  />
                </TableCell>
                <TableCell align="right">
                  {canManage && t.status === "DRAFT" && (
                    <Stack direction="row" spacing={1} sx={{ justifyContent: "flex-end" }}>
                      <Button size="small" variant="contained" onClick={() => postMut.mutate(t.id)}>
                        Post
                      </Button>
                      <Button size="small" color="inherit" onClick={() => cancelMut.mutate(t.id)}>
                        Cancel
                      </Button>
                    </Stack>
                  )}
                </TableCell>
              </TableRow>
            ))}
            {list.data?.length === 0 && (
              <TableRow>
                <TableCell colSpan={7}>No internal transfers to show.</TableCell>
              </TableRow>
            )}
          </TableBody>
        </Table>
      </TableContainer>

      <Dialog open={openCreate} onClose={() => setOpenCreate(false)} maxWidth="sm" fullWidth>
        <DialogTitle>New internal transfer</DialogTitle>
        <DialogContent sx={{ display: "flex", flexDirection: "column", gap: 2, pt: 1 }}>
          <TextField select label="From warehouse" value={fromWh} onChange={(e) => setFromWh(e.target.value)} size="small">
            {(warehouses.data ?? []).map((w) => <MenuItem key={w.id} value={w.id}>{w.code} – {w.name}</MenuItem>)}
          </TextField>
          <TextField select label="To warehouse" value={toWh} onChange={(e) => setToWh(e.target.value)} size="small">
            {(warehouses.data ?? []).map((w) => <MenuItem key={w.id} value={w.id}>{w.code} – {w.name}</MenuItem>)}
          </TextField>
          <TextField
            select
            label="Item"
            value={itemId}
            onChange={(e) => {
              const id = e.target.value;
              setItemId(id);
              const found = items.data?.find((i) => i.id === id);
              if (found) setUom(found.baseUom);
            }}
            size="small"
          >
            {(items.data ?? []).map((i) => <MenuItem key={i.id} value={i.id}>{i.code} – {i.name}</MenuItem>)}
          </TextField>
          <Stack direction="row" spacing={2}>
            <TextField select label="Class" value={invClass} onChange={(e) => setInvClass(e.target.value as InventoryClass)} size="small" fullWidth>
              {CLASSES.map((c) => <MenuItem key={c} value={c}>{c}</MenuItem>)}
            </TextField>
            <TextField label="Qty" type="number" value={qty} onChange={(e) => setQty(e.target.value)} size="small" fullWidth />
            <TextField label="UoM" value={uom} onChange={(e) => setUom(e.target.value)} size="small" fullWidth />
          </Stack>
          <TextField label="Reason" value={reason} onChange={(e) => setReason(e.target.value)} size="small" />
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setOpenCreate(false)}>Close</Button>
          <Button
            variant="contained"
            disabled={!fromWh || !toWh || !itemId || createMut.isPending}
            onClick={() => createMut.mutate()}
          >
            Create draft
          </Button>
        </DialogActions>
      </Dialog>
    </Box>
  );
}
