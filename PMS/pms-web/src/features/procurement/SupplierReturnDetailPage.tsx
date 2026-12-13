import { useRef, useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Link as RouterLink, useParams } from "react-router-dom";
import {
  Alert, Box, Button, Chip, Link, Paper, Stack, Table, TableBody,
  TableCell, TableContainer, TableHead, TableRow, TextField, Typography,
} from "@mui/material";
import PageSkeleton from "../../components/PageSkeleton";
import { useAuthStore } from "../../store/authStore";
import { procurementApi } from "./api";
import { apiMessage, qtyText, supplierReturnColor, titleCase } from "./statusColor";

export default function SupplierReturnDetailPage() {
  const { id = "" } = useParams();
  const qc = useQueryClient();
  const me = useAuthStore((s) => s.profile?.id);
  const canManage = useAuthStore((s) => s.hasPermission("PROC_MANAGE"));
  const canApprove = useAuthStore((s) => s.hasPermission("PROC_APPROVE"));
  const canDispatch = useAuthStore((s) => s.hasPermission("INV_RECEIVE"));

  const detail = useQuery({ queryKey: ["supplier-return", id], queryFn: () => procurementApi.supplierReturn(id) });
  const [note, setNote] = useState("");
  const [error, setError] = useState<string | null>(null);
  const dispatchKey = useRef(crypto.randomUUID());

  const refresh = () => void qc.invalidateQueries({ queryKey: ["supplier-return", id] });

  const act = useMutation({
    mutationFn: (kind: "submit" | "approve" | "reject" | "cancel" | "dispatch" | "close") => {
      if (kind === "submit") return procurementApi.submitSupplierReturn(id);
      if (kind === "approve") return procurementApi.approveSupplierReturn(id, note.trim() || undefined);
      if (kind === "reject") return procurementApi.rejectSupplierReturn(id, note.trim() || "Rejected");
      if (kind === "cancel") return procurementApi.cancelSupplierReturn(id, note.trim() || "Cancelled");
      if (kind === "dispatch") return procurementApi.dispatchSupplierReturn(id, dispatchKey.current);
      return procurementApi.closeSupplierReturn(id);
    },
    onSuccess: (_, kind) => {
      if (kind === "dispatch") dispatchKey.current = crypto.randomUUID();
      setError(null);
      setNote("");
      refresh();
    },
    onError: (e) => setError(apiMessage(e, "The action failed")),
  });

  if (detail.isLoading) return <PageSkeleton />;
  if (detail.isError || !detail.data) {
    return (
      <Box>
        <Alert severity="warning">Supplier return not found or inaccessible.</Alert>
        <Link component={RouterLink} to="/procurement/supplier-returns">Back to supplier returns</Link>
      </Box>
    );
  }

  const r = detail.data;
  const isCreator = canManage && me === r.createdBy;
  const canDecide = canApprove && r.status === "SUBMITTED" && me !== r.submittedBy;

  return (
    <Box>
      <Link component={RouterLink} to="/procurement/supplier-returns">← Supplier returns</Link>
      <Stack direction="row" spacing={1.5} sx={{ alignItems: "center", mt: 1, mb: 1 }}>
        <Typography variant="h5">{r.no}</Typography>
        <Chip color={supplierReturnColor(r.status)} label={titleCase(r.status)} />
        <Chip variant="outlined" label={r.reasonCode} />
      </Stack>
      <Typography color="text.secondary" sx={{ mb: 2 }}>
        Supplier: {r.supplierCode}
        {r.note ? ` · ${r.note}` : ""}
        {r.decisionNote ? ` · Decision: ${r.decisionNote}` : ""}
      </Typography>

      {error && <Alert severity="error" sx={{ mb: 2 }}>{error}</Alert>}

      {r.status !== "CLOSED" && r.status !== "CANCELLED" && (
        <Paper sx={{ p: 2, mb: 2 }}>
          <Stack direction={{ xs: "column", sm: "row" }} spacing={1.5} sx={{ alignItems: "center" }}>
            <TextField size="small" label="Note / reason" fullWidth value={note} onChange={(e) => setNote(e.target.value)} />
            {isCreator && r.status === "DRAFT" && (
              <Button variant="contained" disabled={act.isPending} onClick={() => act.mutate("submit")}>Submit</Button>
            )}
            {canDecide && (
              <>
                <Button variant="contained" color="success" disabled={act.isPending} onClick={() => act.mutate("approve")}>Approve</Button>
                <Button variant="outlined" color="error" disabled={act.isPending} onClick={() => act.mutate("reject")}>Reject</Button>
              </>
            )}
            {canDispatch && r.status === "APPROVED" && (
              <Button variant="contained" disabled={act.isPending} onClick={() => act.mutate("dispatch")}>Dispatch return</Button>
            )}
            {canManage && r.status === "DISPATCHED" && (
              <Button variant="contained" disabled={act.isPending} onClick={() => act.mutate("close")}>Close return</Button>
            )}
            {canManage && (r.status === "DRAFT" || r.status === "SUBMITTED") && (
              <Button color="error" disabled={act.isPending} onClick={() => act.mutate("cancel")}>Cancel</Button>
            )}
          </Stack>
        </Paper>
      )}

      <TableContainer component={Paper}>
        <Table size="small">
          <TableHead>
            <TableRow>
              <TableCell>#</TableCell><TableCell>Item</TableCell><TableCell>Lot</TableCell>
              <TableCell>Class</TableCell><TableCell>Disposition</TableCell><TableCell align="right">Qty</TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {r.lines.map((l) => (
              <TableRow key={l.id}>
                <TableCell>{l.lineNo}</TableCell>
                <TableCell>{l.itemCode} – {l.itemName}</TableCell>
                <TableCell>{l.lotNo ?? "–"}</TableCell>
                <TableCell>{l.inventoryClass}</TableCell>
                <TableCell>{l.disposition}</TableCell>
                <TableCell align="right">{qtyText(l.qty)} {l.uom}</TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      </TableContainer>
    </Box>
  );
}
