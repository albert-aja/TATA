import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { Link as RouterLink, useNavigate } from "react-router-dom";
import { Box, Button, Chip, Link, MenuItem, Paper, Stack, Table, TableBody, TableCell, TableContainer, TableHead, TableRow, TextField, Typography } from "@mui/material";
import { useDebouncedValue } from "../../lib/useDebouncedValue";
import { useAuthStore } from "../../store/authStore";
import { orgApi } from "../org/api";
import WorkOrderFormDialog from "./WorkOrderFormDialog";
import { useWorkOrders } from "./hooks";
import { woColor, woLabel } from "./statusColor";
import { WO_STATUSES, type WoStatus } from "./types";

export default function WorkOrderListPage() {
  const canCreate = useAuthStore((s) => s.hasPermission("WO_MANAGE"));
  const navigate = useNavigate();
  const [status, setStatus] = useState<WoStatus | "">("");
  const [factoryId, setFactoryId] = useState("");
  const [search, setSearch] = useState("");
  const [formOpen, setFormOpen] = useState(false);
  const q = useDebouncedValue(search.trim(), 300);
  const factories = useQuery({ queryKey: ["factories"], queryFn: orgApi.factories });
  const list = useWorkOrders({ status: status || undefined, factoryId: factoryId || undefined, q: q || undefined });
  const factoryCode = (id: string) => factories.data?.find((f) => f.id === id)?.code ?? id.slice(0, 8);

  return (
    <Box>
      <Stack direction="row" sx={{ alignItems: "center", justifyContent: "space-between", mb: 2 }}>
        <Typography variant="h5">Work orders</Typography>
        {canCreate && <Button variant="contained" onClick={() => setFormOpen(true)}>New work order</Button>}
      </Stack>
      <Stack direction={{ xs: "column", md: "row" }} spacing={2} sx={{ mb: 2 }}>
        <TextField label="Search" size="small" value={search} onChange={(e) => setSearch(e.target.value)} sx={{ minWidth: 240 }} />
        <TextField select size="small" label="Status" value={status} sx={{ minWidth: 180 }} onChange={(e) => setStatus(e.target.value as WoStatus | "")}>
          <MenuItem value="">All statuses</MenuItem>
          {WO_STATUSES.map((s) => <MenuItem key={s} value={s}>{woLabel(s)}</MenuItem>)}
        </TextField>
        <TextField select size="small" label="Factory" value={factoryId} sx={{ minWidth: 200 }} onChange={(e) => setFactoryId(e.target.value)}>
          <MenuItem value="">All factories</MenuItem>
          {(factories.data ?? []).map((f) => <MenuItem key={f.id} value={f.id}>{f.code} – {f.name}</MenuItem>)}
        </TextField>
      </Stack>
      <TableContainer component={Paper}>
        <Table size="small">
          <TableHead>
            <TableRow>
              <TableCell>Number</TableCell><TableCell>Product</TableCell><TableCell align="right">Quantity</TableCell><TableCell>Factory</TableCell>
              <TableCell>Start</TableCell><TableCell>Priority</TableCell><TableCell>Status</TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {(list.data ?? []).map((w) => (
              <TableRow key={w.id} hover>
                <TableCell><Link component={RouterLink} to={`/work-orders/${w.id}`}>{w.no}</Link></TableCell>
                <TableCell>{w.itemCode} – {w.itemName}</TableCell>
                <TableCell align="right">{Number(w.plannedQty).toLocaleString("en-US", { maximumFractionDigits: 4 })} {w.uom}</TableCell>
                <TableCell>{factoryCode(w.factoryId)}</TableCell>
                <TableCell>{w.plannedStart ?? "–"}</TableCell>
                <TableCell>{w.priority}</TableCell>
                <TableCell><Chip size="small" color={woColor(w.status)} label={woLabel(w.status)} /></TableCell>
              </TableRow>
            ))}
            {list.data?.length === 0 && <TableRow><TableCell colSpan={7}>No work orders to show.</TableCell></TableRow>}
          </TableBody>
        </Table>
      </TableContainer>
      {canCreate && formOpen && <WorkOrderFormDialog open onClose={() => setFormOpen(false)} onCreated={(id) => void navigate(`/work-orders/${id}`)} />}
    </Box>
  );
}
