import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { Link as RouterLink } from "react-router-dom";
import { Box, Button, Chip, Link, MenuItem, Paper, Stack, Table, TableBody, TableCell, TableContainer, TableHead, TableRow, TextField, Typography } from "@mui/material";
import { useAuthStore } from "../../store/authStore";
import { orgApi } from "../org/api";
import { useReceipts } from "./hooks";
import { receiptStatusColor, titleCase } from "./statusColor";
import type { ReceiptStatus } from "./types";

const STATUSES: ReceiptStatus[] = ["DRAFT", "POSTED", "CANCELLED"];

export default function ReceiptListPage() {
  const canReceive = useAuthStore((s) => s.hasPermission("INV_RECEIVE"));
  const [status, setStatus] = useState<ReceiptStatus | "">("");
  const warehouses = useQuery({ queryKey: ["all-warehouses"], queryFn: orgApi.warehouses });
  const list = useReceipts({ status: status || undefined });
  const code = (id: string) => warehouses.data?.find((w) => w.id === id)?.code ?? id.slice(0, 8);

  return (
    <Box>
      <Stack direction="row" sx={{ alignItems: "center", justifyContent: "space-between", mb: 2 }}>
        <Typography variant="h5">Goods receipts</Typography>
        {canReceive && <Button component={RouterLink} to="/procurement/receipts/new" variant="contained">New goods receipt</Button>}
      </Stack>
      <TextField select size="small" label="Status" value={status} sx={{ minWidth: 180, mb: 2 }} onChange={(e) => setStatus(e.target.value as ReceiptStatus | "")}>
        <MenuItem value="">All statuses</MenuItem>
        {STATUSES.map((s) => <MenuItem key={s} value={s}>{titleCase(s)}</MenuItem>)}
      </TextField>
      <TableContainer component={Paper}>
        <Table size="small">
          <TableHead><TableRow><TableCell>Number</TableCell><TableCell>Warehouse</TableCell><TableCell>Supplier</TableCell><TableCell>Lines</TableCell><TableCell>Status</TableCell><TableCell>Created</TableCell></TableRow></TableHead>
          <TableBody>
            {(list.data ?? []).map((r) => (
              <TableRow key={r.id} hover>
                <TableCell><Link component={RouterLink} to={`/procurement/receipts/${r.id}`}>{r.no}</Link></TableCell>
                <TableCell>{code(r.warehouseId)}</TableCell>
                <TableCell>{r.supplierCode}</TableCell>
                <TableCell>{r.lineCount}</TableCell>
                <TableCell><Chip size="small" color={receiptStatusColor(r.status)} label={titleCase(r.status)} /></TableCell>
                <TableCell>{r.createdAt.slice(0, 10)}</TableCell>
              </TableRow>
            ))}
            {list.data?.length === 0 && <TableRow><TableCell colSpan={6}>No goods receipts to show.</TableCell></TableRow>}
          </TableBody>
        </Table>
      </TableContainer>
    </Box>
  );
}
