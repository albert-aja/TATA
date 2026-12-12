import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { Link as RouterLink } from "react-router-dom";
import { Box, Button, Chip, Link, MenuItem, Paper, Stack, Table, TableBody, TableCell, TableContainer, TableHead, TableRow, TextField, Typography } from "@mui/material";
import { useAuthStore } from "../../store/authStore";
import { orgApi } from "../org/api";
import PoFormDialog from "./PoFormDialog";
import { usePurchaseOrders, useSuppliers } from "./hooks";
import { poStatusColor, titleCase } from "./statusColor";
import type { PoStatus } from "./types";

const STATUSES: PoStatus[] = ["DRAFT", "SUBMITTED", "APPROVED", "PARTIAL", "CLOSED", "REJECTED", "CANCELLED"];

export default function PoListPage() {
  const canManage = useAuthStore((s) => s.hasPermission("PROC_MANAGE"));
  const [status, setStatus] = useState<PoStatus | "">("");
  const [supplierId, setSupplierId] = useState("");
  const [formOpen, setFormOpen] = useState(false);
  const suppliers = useSuppliers();
  const factories = useQuery({ queryKey: ["factories"], queryFn: orgApi.factories });
  const list = usePurchaseOrders({ status: status || undefined, supplierId: supplierId || undefined });
  const factoryCode = (id: string) => factories.data?.find((f) => f.id === id)?.code ?? id.slice(0, 8);

  return (
    <Box>
      <Stack direction="row" sx={{ alignItems: "center", justifyContent: "space-between", mb: 2 }}>
        <Typography variant="h5">Purchase orders</Typography>
        {canManage && <Button variant="contained" onClick={() => setFormOpen(true)}>New purchase order</Button>}
      </Stack>
      <Stack direction={{ xs: "column", md: "row" }} spacing={2} sx={{ mb: 2 }}>
        <TextField select size="small" label="Status" value={status} sx={{ minWidth: 180 }} onChange={(e) => setStatus(e.target.value as PoStatus | "")}>
          <MenuItem value="">All statuses</MenuItem>
          {STATUSES.map((s) => <MenuItem key={s} value={s}>{titleCase(s)}</MenuItem>)}
        </TextField>
        <TextField select size="small" label="Supplier" value={supplierId} sx={{ minWidth: 220 }} onChange={(e) => setSupplierId(e.target.value)}>
          <MenuItem value="">All suppliers</MenuItem>
          {(suppliers.data ?? []).map((s) => <MenuItem key={s.id} value={s.id}>{s.code} – {s.name}</MenuItem>)}
        </TextField>
      </Stack>
      <TableContainer component={Paper}>
        <Table size="small">
          <TableHead><TableRow><TableCell>Number</TableCell><TableCell>Factory</TableCell><TableCell>Supplier</TableCell><TableCell>Expected</TableCell><TableCell>Lines</TableCell><TableCell>Status</TableCell></TableRow></TableHead>
          <TableBody>
            {(list.data ?? []).map((p) => (
              <TableRow key={p.id} hover>
                <TableCell><Link component={RouterLink} to={`/procurement/purchase-orders/${p.id}`}>{p.no}</Link></TableCell>
                <TableCell>{factoryCode(p.factoryId)}</TableCell>
                <TableCell>{p.supplierCode}</TableCell>
                <TableCell>{p.expectedDate ?? ""}</TableCell>
                <TableCell>{p.lineCount}</TableCell>
                <TableCell><Chip size="small" color={poStatusColor(p.status)} label={titleCase(p.status)} /></TableCell>
              </TableRow>
            ))}
            {list.data?.length === 0 && <TableRow><TableCell colSpan={6}>No purchase orders to show.</TableCell></TableRow>}
          </TableBody>
        </Table>
      </TableContainer>
      {canManage && formOpen && <PoFormDialog open onClose={() => setFormOpen(false)} />}
    </Box>
  );
}
