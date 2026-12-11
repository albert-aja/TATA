import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { Link as RouterLink } from "react-router-dom";
import { Box, Button, Chip, Link, MenuItem, Paper, Stack, Table, TableBody, TableCell, TableContainer, TableHead, TableRow, TextField, Typography } from "@mui/material";
import { useAuthStore } from "../../store/authStore";
import { orgApi } from "../org/api";
import AdjustmentFormDialog from "./AdjustmentFormDialog";
import { useAdjustments } from "./hooks";
import { statusColor } from "./statusColor";
import type { AdjustmentStatus } from "./types";

const STATUSES: AdjustmentStatus[] = ["DRAFT", "SUBMITTED", "POSTED", "REJECTED", "CANCELLED"];

export default function AdjustmentListPage() {
  const canCreate = useAuthStore((s) => s.hasPermission("INV_ADJUST"));
  const [status, setStatus] = useState<AdjustmentStatus | "">("");
  const [warehouseId, setWarehouseId] = useState("");
  const [formOpen, setFormOpen] = useState(false);
  const warehouses = useQuery({ queryKey: ["all-warehouses"], queryFn: orgApi.warehouses });
  const list = useAdjustments({ status: status || undefined, warehouseId: warehouseId || undefined });
  const warehouseCode = (id: string) => warehouses.data?.find((w) => w.id === id)?.code ?? id.slice(0, 8);

  return (
    <Box>
      <Stack direction="row" sx={{ alignItems: "center", justifyContent: "space-between", mb: 2 }}>
        <Typography variant="h5">Stock adjustments</Typography>
        {canCreate && <Button variant="contained" onClick={() => setFormOpen(true)}>New adjustment</Button>}
      </Stack>
      <Stack direction={{ xs: "column", md: "row" }} spacing={2} sx={{ mb: 2 }}>
        <TextField select size="small" label="Status" value={status} sx={{ minWidth: 180 }} onChange={(e) => setStatus(e.target.value as AdjustmentStatus | "")}>
          <MenuItem value="">All statuses</MenuItem>
          {STATUSES.map((s) => <MenuItem key={s} value={s}>{s.charAt(0) + s.slice(1).toLowerCase()}</MenuItem>)}
        </TextField>
        <TextField select size="small" label="Warehouse" value={warehouseId} sx={{ minWidth: 200 }} onChange={(e) => setWarehouseId(e.target.value)}>
          <MenuItem value="">All warehouses</MenuItem>
          {(warehouses.data ?? []).map((w) => <MenuItem key={w.id} value={w.id}>{w.code} – {w.name}</MenuItem>)}
        </TextField>
      </Stack>
      <TableContainer component={Paper}>
        <Table size="small">
          <TableHead><TableRow><TableCell>Number</TableCell><TableCell>Warehouse</TableCell><TableCell>Reason</TableCell><TableCell>Lines</TableCell><TableCell>Status</TableCell><TableCell>Created</TableCell></TableRow></TableHead>
          <TableBody>
            {(list.data ?? []).map((a) => (
              <TableRow key={a.id} hover>
                <TableCell><Link component={RouterLink} to={`/warehouse/adjustments/${a.id}`}>{a.no}</Link></TableCell>
                <TableCell>{warehouseCode(a.warehouseId)}</TableCell>
                <TableCell>{a.reason}</TableCell>
                <TableCell>{a.lineCount}</TableCell>
                <TableCell><Chip size="small" color={statusColor(a.status)} label={a.status.charAt(0) + a.status.slice(1).toLowerCase()} /></TableCell>
                <TableCell>{a.createdAt.slice(0, 10)}</TableCell>
              </TableRow>
            ))}
            {list.data?.length === 0 && <TableRow><TableCell colSpan={6}>No adjustments to show.</TableCell></TableRow>}
          </TableBody>
        </Table>
      </TableContainer>
      {canCreate && <AdjustmentFormDialog open={formOpen} onClose={() => setFormOpen(false)} />}
    </Box>
  );
}
