import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import {
  Alert, Box, Button, MenuItem, Paper, Stack, Table, TableBody, TableCell, TableContainer, TableHead, TableRow, TextField, Typography,
} from "@mui/material";
import { orgApi } from "../org/api";
import { itemsApi } from "../items/api";
import { inventoryApi } from "./api";
import { useStock } from "./hooks";
import { INVENTORY_CLASSES, type InventoryClass, type Mismatch } from "./types";

const qty = (n: number) => Number(n).toLocaleString("en-US", { maximumFractionDigits: 4 });

export default function StockPage() {
  const [factoryId, setFactoryId] = useState("");
  const [warehouseId, setWarehouseId] = useState("");
  const [itemId, setItemId] = useState("");
  const [inventoryClass, setInventoryClass] = useState<InventoryClass | "">("");
  const [mismatches, setMismatches] = useState<Mismatch[] | null>(null);
  const [reconciling, setReconciling] = useState(false);

  const factories = useQuery({ queryKey: ["factories"], queryFn: orgApi.factories });
  const warehouses = useQuery({ queryKey: ["warehouses", factoryId], queryFn: () => orgApi.warehousesOfFactory(factoryId), enabled: !!factoryId });
  const items = useQuery({ queryKey: ["items", {}], queryFn: () => itemsApi.list({}) });
  const stock = useStock({
    factoryId: factoryId || undefined, warehouseId: warehouseId || undefined, itemId: itemId || undefined, inventoryClass: inventoryClass || undefined,
  });

  const itemCode = (id: string) => items.data?.find((i) => i.id === id)?.code ?? id;
  const runReconcile = async () => {
    setReconciling(true);
    try {
      setMismatches(await inventoryApi.reconcile(factoryId));
    } catch {
      setMismatches(null);
    } finally {
      setReconciling(false);
    }
  };

  return (
    <Box>
      <Typography variant="h5" gutterBottom>Stock</Typography>
      <Stack direction={{ xs: "column", md: "row" }} spacing={2} sx={{ mb: 2, alignItems: { md: "center" } }}>
        <TextField select size="small" label="Factory" value={factoryId} sx={{ minWidth: 200 }}
          onChange={(e) => { setFactoryId(e.target.value); setWarehouseId(""); setMismatches(null); }}>
          <MenuItem value="">All factories</MenuItem>
          {(factories.data ?? []).map((f) => <MenuItem key={f.id} value={f.id}>{f.code} – {f.name}</MenuItem>)}
        </TextField>
        <TextField select size="small" label="Warehouse" value={warehouseId} disabled={!factoryId} sx={{ minWidth: 200 }} onChange={(e) => setWarehouseId(e.target.value)}>
          <MenuItem value="">All warehouses</MenuItem>
          {(warehouses.data ?? []).map((w) => <MenuItem key={w.id} value={w.id}>{w.code} – {w.name}</MenuItem>)}
        </TextField>
        <TextField select size="small" label="Item" value={itemId} sx={{ minWidth: 220 }} onChange={(e) => setItemId(e.target.value)}>
          <MenuItem value="">All items</MenuItem>
          {(items.data ?? []).map((i) => <MenuItem key={i.id} value={i.id}>{i.code} – {i.name}</MenuItem>)}
        </TextField>
        <TextField select size="small" label="Class" value={inventoryClass} sx={{ minWidth: 160 }} onChange={(e) => setInventoryClass(e.target.value as InventoryClass | "")}>
          <MenuItem value="">All classes</MenuItem>
          {INVENTORY_CLASSES.map((c) => <MenuItem key={c} value={c}>{c}</MenuItem>)}
        </TextField>
        <Button variant="outlined" disabled={!factoryId || reconciling} onClick={runReconcile}>Reconcile</Button>
      </Stack>

      {mismatches && mismatches.length === 0 && <Alert severity="success" sx={{ mb: 2 }}>No mismatches: the ledger and the balances agree.</Alert>}
      {mismatches && mismatches.length > 0 && (
        <Alert severity="error" sx={{ mb: 2 }}>
          {mismatches.map((m, i) => (
            <div key={i}>Item {itemCode(m.itemId)} ({m.inventoryClass}): ledger {qty(m.ledgerQty)} vs balance {qty(m.balanceQty)}</div>
          ))}
        </Alert>
      )}

      <TableContainer component={Paper}>
        <Table size="small">
          <TableHead>
            <TableRow>
              <TableCell>Item</TableCell><TableCell>Warehouse</TableCell><TableCell>Lot</TableCell><TableCell>Expires</TableCell>
              <TableCell>Class</TableCell><TableCell align="right">On hand</TableCell><TableCell align="right">Reserved</TableCell><TableCell align="right">Available</TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {(stock.data ?? []).map((r, i) => {
              const reserved = r.qtyReserved ?? 0;
              const available = r.qtyAvailable ?? (r.qtyOnHand - reserved);
              return (
                <TableRow key={i} hover>
                  <TableCell><div>{r.itemName}</div><Typography variant="caption" color="text.secondary">{r.itemCode}</Typography></TableCell>
                  <TableCell>{warehouses.data?.find((w) => w.id === r.warehouseId)?.code ?? r.warehouseId.slice(0, 8)}</TableCell>
                  <TableCell>{r.lotNo ?? "–"}</TableCell>
                  <TableCell>{r.expiresAt ? r.expiresAt.slice(0, 10) : "–"}</TableCell>
                  <TableCell>{r.inventoryClass}</TableCell>
                  <TableCell align="right">{qty(r.qtyOnHand)} {r.baseUom}</TableCell>
                  <TableCell align="right">{qty(reserved)}</TableCell>
                  <TableCell align="right">{qty(available)}</TableCell>
                </TableRow>
              );
            })}
            {stock.data?.length === 0 && <TableRow><TableCell colSpan={8}>No stock to show.</TableCell></TableRow>}
          </TableBody>
        </Table>
      </TableContainer>
    </Box>
  );
}
