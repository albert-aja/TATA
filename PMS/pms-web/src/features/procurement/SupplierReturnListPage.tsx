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
import { procurementApi } from "./api";
import { apiMessage, supplierReturnColor, titleCase } from "./statusColor";
import type { SupplierReturnDisposition, SupplierReturnStatus } from "./types";

export default function SupplierReturnListPage() {
  const canManage = useAuthStore((s) => s.hasPermission("PROC_MANAGE"));
  const navigate = useNavigate();
  const qc = useQueryClient();

  const [status, setStatus] = useState<SupplierReturnStatus | "">("");
  const [openNew, setOpenNew] = useState(false);
  const [warehouseId, setWarehouseId] = useState("");
  const [supplierId, setSupplierId] = useState("");
  const [itemId, setItemId] = useState("");
  const [lotNo, setLotNo] = useState("");
  const [qty, setQty] = useState("1");
  const [uom, setUom] = useState("PCS");
  const [reasonCode, setReasonCode] = useState("DEFECTIVE_LOT");
  const [disposition, setDisposition] = useState<SupplierReturnDisposition>("RETURN");
  const [error, setError] = useState<string | null>(null);
  const createKey = useRef(crypto.randomUUID());

  const list = useQuery({
    queryKey: ["supplier-returns", status],
    queryFn: () => procurementApi.supplierReturns({ status: status || undefined }),
  });
  const warehouses = useQuery({ queryKey: ["warehouses"], queryFn: orgApi.warehouses, enabled: openNew });
  const suppliers = useQuery({ queryKey: ["suppliers-active"], queryFn: () => procurementApi.suppliers(true), enabled: openNew });
  const items = useQuery({ queryKey: ["items-for-srt"], queryFn: () => itemsApi.list({ status: "ACTIVE" }), enabled: openNew });

  const create = useMutation({
    mutationFn: () =>
      procurementApi.createSupplierReturn({
        warehouseId: warehouseId || warehouses.data?.[0]?.id || "",
        supplierId: supplierId || suppliers.data?.[0]?.id || "",
        reasonCode: reasonCode.trim(),
        lines: [{
          itemId,
          lotNo: lotNo.trim() || undefined,
          qty: Number(qty),
          uom: uom.trim().toUpperCase(),
          disposition,
        }],
      }, createKey.current),
    onSuccess: (res) => {
      createKey.current = crypto.randomUUID();
      setOpenNew(false);
      setError(null);
      void qc.invalidateQueries({ queryKey: ["supplier-returns"] });
      void navigate(`/procurement/supplier-returns/${res.id}`);
    },
    onError: (e) => setError(apiMessage(e, "Failed to create supplier return")),
  });

  return (
    <Box>
      <Stack direction="row" sx={{ alignItems: "center", justifyContent: "space-between", mb: 2 }}>
        <Typography variant="h5">Supplier returns</Typography>
        {canManage && <Button variant="contained" onClick={() => setOpenNew(true)}>New supplier return</Button>}
      </Stack>

      <Stack direction="row" spacing={2} sx={{ mb: 2 }}>
        <TextField select size="small" label="Status" value={status} sx={{ minWidth: 180 }}
          onChange={(e) => setStatus(e.target.value as SupplierReturnStatus | "")}>
          <MenuItem value="">All statuses</MenuItem>
          <MenuItem value="DRAFT">Draft</MenuItem>
          <MenuItem value="SUBMITTED">Submitted</MenuItem>
          <MenuItem value="APPROVED">Approved</MenuItem>
          <MenuItem value="DISPATCHED">Dispatched</MenuItem>
          <MenuItem value="CLOSED">Closed</MenuItem>
          <MenuItem value="CANCELLED">Cancelled</MenuItem>
        </TextField>
      </Stack>

      <TableContainer component={Paper}>
        <Table size="small">
          <TableHead>
            <TableRow>
              <TableCell>Number</TableCell><TableCell>Supplier</TableCell><TableCell>Reason</TableCell>
              <TableCell>Lines</TableCell><TableCell>Created</TableCell><TableCell>Status</TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {(list.data ?? []).map((r) => (
              <TableRow key={r.id} hover>
                <TableCell><Link component={RouterLink} to={`/procurement/supplier-returns/${r.id}`}>{r.no}</Link></TableCell>
                <TableCell>{r.supplierCode}</TableCell>
                <TableCell>{r.reasonCode}</TableCell>
                <TableCell>{r.lineCount}</TableCell>
                <TableCell>{r.createdAt.slice(0, 10)}</TableCell>
                <TableCell><Chip size="small" color={supplierReturnColor(r.status)} label={titleCase(r.status)} /></TableCell>
              </TableRow>
            ))}
            {list.data?.length === 0 && <TableRow><TableCell colSpan={6}>No supplier returns found.</TableCell></TableRow>}
          </TableBody>
        </Table>
      </TableContainer>

      <Dialog open={openNew} onClose={() => setOpenNew(false)} maxWidth="sm" fullWidth>
        <DialogTitle>New supplier return</DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ mt: 1 }}>
            {error && <Alert severity="error">{error}</Alert>}
            <TextField select label="Warehouse" size="small" value={warehouseId || warehouses.data?.[0]?.id || ""}
              onChange={(e) => setWarehouseId(e.target.value)}>
              {(warehouses.data ?? []).map((w) => <MenuItem key={w.id} value={w.id}>{w.code} – {w.name}</MenuItem>)}
            </TextField>
            <TextField select label="Supplier" size="small" value={supplierId || suppliers.data?.[0]?.id || ""}
              onChange={(e) => setSupplierId(e.target.value)}>
              {(suppliers.data ?? []).map((s) => <MenuItem key={s.id} value={s.id}>{s.code} – {s.name}</MenuItem>)}
            </TextField>
            <TextField select label="Item" size="small" value={itemId} onChange={(e) => {
              const id = e.target.value;
              setItemId(id);
              const found = items.data?.find((i) => i.id === id);
              if (found) setUom(found.baseUom);
            }} required>
              {(items.data ?? []).map((i) => <MenuItem key={i.id} value={i.id}>{i.code} – {i.name}</MenuItem>)}
            </TextField>
            <Stack direction="row" spacing={2}>
              <TextField label="Lot no (if tracked)" size="small" fullWidth value={lotNo} onChange={(e) => setLotNo(e.target.value)} />
              <TextField label="Qty" type="number" size="small" sx={{ width: 120 }} value={qty} onChange={(e) => setQty(e.target.value)} />
              <TextField label="UoM" size="small" sx={{ width: 100 }} value={uom} onChange={(e) => setUom(e.target.value)} />
            </Stack>
            <Stack direction="row" spacing={2}>
              <TextField label="Reason code" size="small" fullWidth value={reasonCode} onChange={(e) => setReasonCode(e.target.value)} />
              <TextField select label="Disposition" size="small" fullWidth value={disposition}
                onChange={(e) => setDisposition(e.target.value as SupplierReturnDisposition)}>
                <MenuItem value="RETURN">RETURN</MenuItem>
                <MenuItem value="CREDIT_ONLY">CREDIT_ONLY</MenuItem>
                <MenuItem value="REPLACE">REPLACE</MenuItem>
              </TextField>
            </Stack>
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setOpenNew(false)}>Cancel</Button>
          <Button variant="contained" disabled={create.isPending || !itemId} onClick={() => create.mutate()}>Save draft</Button>
        </DialogActions>
      </Dialog>
    </Box>
  );
}
