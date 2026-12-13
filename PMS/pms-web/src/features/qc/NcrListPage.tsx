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
import { qcApi } from "./api";
import { ncrStatusColor } from "./statusColor";
import type { NcrDisposition, NcrStatus } from "./types";

const errorMsg = (e: unknown) =>
  (e as { response?: { data?: { message?: string } } } | null)?.response?.data?.message ?? "Failed to create NCR";

export default function NcrListPage() {
  const canManage = useAuthStore((s) => s.hasPermission("QC_NCR_MANAGE"));
  const navigate = useNavigate();
  const qc = useQueryClient();

  const [factoryId, setFactoryId] = useState("");
  const [status, setStatus] = useState<NcrStatus | "">("");
  const [disposition, setDisposition] = useState<NcrDisposition | "">("");
  const [openNew, setOpenNew] = useState(false);

  const [newFactoryId, setNewFactoryId] = useState("");
  const [newItemId, setNewItemId] = useState("");
  const [newQty, setNewQty] = useState("1");
  const [newTitle, setNewTitle] = useState("");
  const [newDisposition, setNewDisposition] = useState<NcrDisposition>("REWORK");
  const [newDescription, setNewDescription] = useState("");
  const [error, setError] = useState<string | null>(null);
  const createKey = useRef(crypto.randomUUID());

  const factories = useQuery({ queryKey: ["factories"], queryFn: orgApi.factories });
  const items = useQuery({ queryKey: ["items-for-ncr"], queryFn: () => itemsApi.list({ status: "ACTIVE" }), enabled: openNew });
  const list = useQuery({
    queryKey: ["qc-ncrs", factoryId, status, disposition],
    queryFn: () => qcApi.ncrs({
      factoryId: factoryId || undefined,
      status: status || undefined,
      disposition: disposition || undefined,
    }),
  });

  const create = useMutation({
    mutationFn: () =>
      qcApi.createNcr({
        factoryId: newFactoryId || factories.data?.[0]?.id || "",
        itemId: newItemId,
        qty: Number(newQty),
        title: newTitle.trim(),
        description: newDescription.trim() || undefined,
        disposition: newDisposition,
      }, createKey.current),
    onSuccess: (res) => {
      createKey.current = crypto.randomUUID();
      setOpenNew(false);
      setError(null);
      void qc.invalidateQueries({ queryKey: ["qc-ncrs"] });
      void navigate(`/quality/ncr/${res.id}`);
    },
    onError: (e) => setError(errorMsg(e)),
  });

  return (
    <Box>
      <Stack direction="row" sx={{ alignItems: "center", justifyContent: "space-between", mb: 2 }}>
        <Typography variant="h5">Non-conformance reports (NCR)</Typography>
        {canManage && <Button variant="contained" onClick={() => setOpenNew(true)}>New NCR</Button>}
      </Stack>

      <Stack direction={{ xs: "column", md: "row" }} spacing={2} sx={{ mb: 2 }}>
        <TextField select size="small" label="Factory" value={factoryId} sx={{ minWidth: 200 }} onChange={(e) => setFactoryId(e.target.value)}>
          <MenuItem value="">All factories</MenuItem>
          {(factories.data ?? []).map((f) => <MenuItem key={f.id} value={f.id}>{f.code} – {f.name}</MenuItem>)}
        </TextField>
        <TextField select size="small" label="Status" value={status} sx={{ minWidth: 160 }} onChange={(e) => setStatus(e.target.value as NcrStatus | "")}>
          <MenuItem value="">All statuses</MenuItem>
          <MenuItem value="OPEN">Open</MenuItem>
          <MenuItem value="SUBMITTED">Submitted</MenuItem>
          <MenuItem value="APPROVED">Approved</MenuItem>
          <MenuItem value="CLOSED">Closed</MenuItem>
          <MenuItem value="CANCELLED">Cancelled</MenuItem>
        </TextField>
        <TextField select size="small" label="Disposition" value={disposition} sx={{ minWidth: 180 }}
          onChange={(e) => setDisposition(e.target.value as NcrDisposition | "")}>
          <MenuItem value="">All dispositions</MenuItem>
          <MenuItem value="REWORK">Rework</MenuItem>
          <MenuItem value="SCRAP">Scrap</MenuItem>
          <MenuItem value="USE_AS_IS">Use as-is</MenuItem>
          <MenuItem value="RETURN_TO_SUPPLIER">Return to supplier</MenuItem>
        </TextField>
      </Stack>

      <TableContainer component={Paper}>
        <Table size="small">
          <TableHead>
            <TableRow>
              <TableCell>Number</TableCell><TableCell>Title</TableCell><TableCell>Item</TableCell>
              <TableCell>Lot</TableCell><TableCell align="right">Qty</TableCell>
              <TableCell>Disposition</TableCell><TableCell>Status</TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {(list.data ?? []).map((n) => (
              <TableRow key={n.id} hover>
                <TableCell><Link component={RouterLink} to={`/quality/ncr/${n.id}`}>{n.no}</Link></TableCell>
                <TableCell>{n.title}</TableCell>
                <TableCell>{n.itemCode} – {n.itemName}</TableCell>
                <TableCell>{n.lotNo ?? "–"}</TableCell>
                <TableCell align="right">{n.qty} {n.uom}</TableCell>
                <TableCell>{n.disposition}</TableCell>
                <TableCell><Chip size="small" color={ncrStatusColor(n.status)} label={n.status} /></TableCell>
              </TableRow>
            ))}
            {list.data?.length === 0 && <TableRow><TableCell colSpan={7}>No NCRs found.</TableCell></TableRow>}
          </TableBody>
        </Table>
      </TableContainer>

      <Dialog open={openNew} onClose={() => setOpenNew(false)} maxWidth="sm" fullWidth>
        <DialogTitle>New NCR</DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ mt: 1 }}>
            {error && <Alert severity="error">{error}</Alert>}
            <TextField select label="Factory" size="small" value={newFactoryId || factories.data?.[0]?.id || ""}
              onChange={(e) => setNewFactoryId(e.target.value)}>
              {(factories.data ?? []).map((f) => <MenuItem key={f.id} value={f.id}>{f.code} – {f.name}</MenuItem>)}
            </TextField>
            <TextField select label="Item" size="small" value={newItemId} onChange={(e) => setNewItemId(e.target.value)} required>
              {(items.data ?? []).map((i) => <MenuItem key={i.id} value={i.id}>{i.code} – {i.name}</MenuItem>)}
            </TextField>
            <Stack direction="row" spacing={2}>
              <TextField label="Quantity" type="number" size="small" value={newQty} onChange={(e) => setNewQty(e.target.value)} fullWidth />
              <TextField select label="Disposition" size="small" value={newDisposition} fullWidth
                onChange={(e) => setNewDisposition(e.target.value as NcrDisposition)}>
                <MenuItem value="REWORK">REWORK</MenuItem>
                <MenuItem value="SCRAP">SCRAP</MenuItem>
                <MenuItem value="USE_AS_IS">USE_AS_IS</MenuItem>
                <MenuItem value="RETURN_TO_SUPPLIER">RETURN_TO_SUPPLIER</MenuItem>
              </TextField>
            </Stack>
            <TextField label="Title" size="small" value={newTitle} onChange={(e) => setNewTitle(e.target.value)} required />
            <TextField label="Description" size="small" multiline rows={2} value={newDescription}
              onChange={(e) => setNewDescription(e.target.value)} />
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setOpenNew(false)}>Cancel</Button>
          <Button variant="contained" disabled={create.isPending || !newItemId || !newTitle.trim()}
            onClick={() => create.mutate()}>Create NCR</Button>
        </DialogActions>
      </Dialog>
    </Box>
  );
}
