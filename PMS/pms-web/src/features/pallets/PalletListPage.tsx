import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { Link as RouterLink, useNavigate } from "react-router-dom";
import { Box, Button, Chip, Link, MenuItem, Paper, Stack, Table, TableBody, TableCell, TableContainer, TableHead, TableRow, TextField, Typography } from "@mui/material";
import { useAuthStore } from "../../store/authStore";
import { orgApi } from "../org/api";
import PalletCreateDialog from "./PalletCreateDialog";
import { usePallets } from "./hooks";
import type { PalletStatus } from "./types";
import { palletColor, titleCase } from "./util";

export default function PalletListPage() {
  const navigate = useNavigate();
  const canManage = useAuthStore((s) => s.hasPermission("INV_PALLET"));
  const [status, setStatus] = useState<PalletStatus | "">("");
  const [warehouseId, setWarehouseId] = useState("");
  const [code, setCode] = useState("");
  const [createOpen, setCreateOpen] = useState(false);
  const warehouses = useQuery({ queryKey: ["all-warehouses"], queryFn: orgApi.warehouses });
  const list = usePallets({ status: status || undefined, warehouseId: warehouseId || undefined, code: code.trim() || undefined });
  const whCode = (id: string) => warehouses.data?.find((w) => w.id === id)?.code ?? id.slice(0, 8);

  return (
    <Box>
      <Stack direction="row" sx={{ alignItems: "center", justifyContent: "space-between", mb: 2 }}>
        <Typography variant="h5">Pallets</Typography>
        {canManage && <Button variant="contained" onClick={() => setCreateOpen(true)}>New pallet</Button>}
      </Stack>
      <Stack direction={{ xs: "column", md: "row" }} spacing={2} sx={{ mb: 2 }}>
        <TextField select size="small" label="Status" value={status} sx={{ minWidth: 160 }} onChange={(e) => setStatus(e.target.value as PalletStatus | "")}>
          <MenuItem value="">All statuses</MenuItem>
          <MenuItem value="OPEN">Open</MenuItem>
          <MenuItem value="CLOSED">Closed</MenuItem>
        </TextField>
        <TextField select size="small" label="Warehouse" value={warehouseId} sx={{ minWidth: 200 }} onChange={(e) => setWarehouseId(e.target.value)}>
          <MenuItem value="">All warehouses</MenuItem>
          {(warehouses.data ?? []).map((w) => <MenuItem key={w.id} value={w.id}>{w.code} – {w.name}</MenuItem>)}
        </TextField>
        <TextField size="small" label="Pallet code" value={code} onChange={(e) => setCode(e.target.value)} />
      </Stack>
      <TableContainer component={Paper}>
        <Table size="small">
          <TableHead><TableRow><TableCell>Code</TableCell><TableCell>Warehouse</TableCell><TableCell>Lines</TableCell><TableCell>Status</TableCell><TableCell>Created</TableCell></TableRow></TableHead>
          <TableBody>
            {(list.data ?? []).map((p) => (
              <TableRow key={p.id} hover>
                <TableCell><Link component={RouterLink} to={`/warehouse/pallets/${p.id}`}>{p.code}</Link></TableCell>
                <TableCell>{whCode(p.warehouseId)}</TableCell>
                <TableCell>{p.contentCount}</TableCell>
                <TableCell><Chip size="small" color={palletColor(p.status)} label={titleCase(p.status)} /></TableCell>
                <TableCell>{p.createdAt.slice(0, 10)}</TableCell>
              </TableRow>
            ))}
            {list.data?.length === 0 && <TableRow><TableCell colSpan={5}>No pallets to show.</TableCell></TableRow>}
          </TableBody>
        </Table>
      </TableContainer>
      {canManage && createOpen && <PalletCreateDialog open onClose={() => setCreateOpen(false)} onCreated={(id) => void navigate(`/warehouse/pallets/${id}`)} />}
    </Box>
  );
}
