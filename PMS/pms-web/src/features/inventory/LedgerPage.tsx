import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import {
  Box, Button, Chip, MenuItem, Paper, Stack, Table, TableBody, TableCell, TableContainer, TableHead, TableRow, TextField, Typography,
} from "@mui/material";
import { orgApi } from "../org/api";
import { itemsApi } from "../items/api";
import { useLedger } from "./hooks";
import type { LedgerRow } from "./types";

const LIMITS = [100, 250, 500];
const num = (n: number) => Number(n).toLocaleString("en-US", { maximumFractionDigits: 4 });
const signed = (n: number) => `${n > 0 ? "+" : ""}${num(n)}`;
const when = (iso: string) => iso.slice(0, 16).replace("T", " ");

function SerialsCell({ row }: { row: LedgerRow }) {
  const [open, setOpen] = useState(false);
  if (row.serials.length === 0) return <>–</>;
  return (
    <>
      <Button size="small" onClick={() => setOpen((o) => !o)}>{row.serials.length} {row.serials.length === 1 ? "serial" : "serials"}</Button>
      {open && <Typography variant="caption" sx={{ display: "block" }}>{row.serials.join(", ")}</Typography>}
    </>
  );
}

export default function LedgerPage() {
  const [factoryId, setFactoryId] = useState("");
  const [warehouseId, setWarehouseId] = useState("");
  const [itemId, setItemId] = useState("");
  const [from, setFrom] = useState("");
  const [to, setTo] = useState("");
  const [limit, setLimit] = useState(100);

  const factories = useQuery({ queryKey: ["factories"], queryFn: orgApi.factories });
  const warehouses = useQuery({ queryKey: ["warehouses", factoryId], queryFn: () => orgApi.warehousesOfFactory(factoryId), enabled: !!factoryId });
  const items = useQuery({ queryKey: ["items", {}], queryFn: () => itemsApi.list({}) });
  const ledger = useLedger({
    factoryId: factoryId || undefined, warehouseId: warehouseId || undefined, itemId: itemId || undefined,
    from: from ? `${from}T00:00:00.000Z` : undefined, to: to ? `${to}T23:59:59.999Z` : undefined, limit,
  });

  return (
    <Box>
      <Typography variant="h5" gutterBottom>Stock ledger</Typography>
      <Typography color="text.secondary" sx={{ mb: 2 }}>Every stock movement, newest first. Entries are never edited; corrections appear as reversals.</Typography>
      <Stack direction={{ xs: "column", md: "row" }} spacing={2} sx={{ mb: 2, flexWrap: "wrap", rowGap: 2 }}>
        <TextField select size="small" label="Factory" value={factoryId} sx={{ minWidth: 190 }} onChange={(e) => { setFactoryId(e.target.value); setWarehouseId(""); }}>
          <MenuItem value="">All factories</MenuItem>
          {(factories.data ?? []).map((f) => <MenuItem key={f.id} value={f.id}>{f.code} – {f.name}</MenuItem>)}
        </TextField>
        <TextField select size="small" label="Warehouse" value={warehouseId} disabled={!factoryId} sx={{ minWidth: 190 }} onChange={(e) => setWarehouseId(e.target.value)}>
          <MenuItem value="">All warehouses</MenuItem>
          {(warehouses.data ?? []).map((w) => <MenuItem key={w.id} value={w.id}>{w.code} – {w.name}</MenuItem>)}
        </TextField>
        <TextField select size="small" label="Item" value={itemId} sx={{ minWidth: 220 }} onChange={(e) => setItemId(e.target.value)}>
          <MenuItem value="">All items</MenuItem>
          {(items.data ?? []).map((i) => <MenuItem key={i.id} value={i.id}>{i.code} – {i.name}</MenuItem>)}
        </TextField>
        <TextField size="small" label="From" type="date" value={from} onChange={(e) => setFrom(e.target.value)} slotProps={{ inputLabel: { shrink: true } }} />
        <TextField size="small" label="To" type="date" value={to} onChange={(e) => setTo(e.target.value)} slotProps={{ inputLabel: { shrink: true } }} />
        <TextField select size="small" label="Limit" value={limit} sx={{ minWidth: 110 }} onChange={(e) => setLimit(Number(e.target.value))}>
          {LIMITS.map((l) => <MenuItem key={l} value={l}>{l}</MenuItem>)}
        </TextField>
      </Stack>
      <TableContainer component={Paper}>
        <Table size="small">
          <TableHead>
            <TableRow>
              <TableCell>When (UTC)</TableCell><TableCell>Item</TableCell><TableCell>Movement</TableCell><TableCell align="right">Quantity</TableCell>
              <TableCell>Lot</TableCell><TableCell>Serials</TableCell><TableCell>Source</TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {(ledger.data ?? []).map((r) => (
              <TableRow key={r.id} hover>
                <TableCell>{when(r.occurredAt)}</TableCell>
                <TableCell>{r.itemCode}</TableCell>
                <TableCell>
                  <Chip size="small" label={r.movementKind} color={r.qtyDeltaBase > 0 ? "success" : "error"} variant="outlined" />
                  {r.reversesLedgerId && <Chip size="small" label="Reversal" sx={{ ml: 0.5 }} />}
                </TableCell>
                <TableCell align="right">
                  {signed(r.qtyDelta)} {r.uom}
                  {r.qtyDeltaBase !== r.qtyDelta && <Typography variant="caption" color="text.secondary" sx={{ display: "block" }}>= {signed(r.qtyDeltaBase)} base</Typography>}
                </TableCell>
                <TableCell>{r.lotNo ?? "–"}</TableCell>
                <TableCell><SerialsCell row={r} /></TableCell>
                <TableCell>{r.sourceDocType}</TableCell>
              </TableRow>
            ))}
            {ledger.data?.length === 0 && <TableRow><TableCell colSpan={7}>No movements to show.</TableCell></TableRow>}
          </TableBody>
        </Table>
      </TableContainer>
    </Box>
  );
}
