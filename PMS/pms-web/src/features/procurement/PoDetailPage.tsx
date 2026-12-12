import { useState } from "react";
import { Link as RouterLink, useParams } from "react-router-dom";
import {
  Alert, Box, Button, Chip, Dialog, DialogActions, DialogContent, DialogTitle, Link, Paper, Stack, Table, TableBody, TableCell, TableContainer, TableHead, TableRow, TextField, Typography,
} from "@mui/material";
import PageSkeleton from "../../components/PageSkeleton";
import { useAuthStore } from "../../store/authStore";
import PoFormDialog from "./PoFormDialog";
import { usePoAction, usePurchaseOrder, type PoAction } from "./hooks";
import { apiMessage, httpStatus, poStatusColor, qtyText, titleCase } from "./statusColor";

export default function PoDetailPage() {
  const { id = "" } = useParams();
  const po = usePurchaseOrder(id);
  const act = usePoAction(id);
  const me = useAuthStore((s) => s.profile?.id);
  const canManage = useAuthStore((s) => s.hasPermission("PROC_MANAGE"));
  const canApprove = useAuthStore((s) => s.hasPermission("PROC_APPROVE"));
  const canReceive = useAuthStore((s) => s.hasPermission("INV_RECEIVE"));
  const [error, setError] = useState<string | null>(null);
  const [decision, setDecision] = useState<"approve" | "reject" | null>(null);
  const [note, setNote] = useState("");
  const [noteError, setNoteError] = useState(false);
  const [dialogError, setDialogError] = useState<string | null>(null);
  const [editOpen, setEditOpen] = useState(false);

  if (po.isLoading) return <PageSkeleton />;
  if (po.isError) {
    return (
      <Box>
        <Alert severity="warning">{httpStatus(po.error) === 404 ? "Purchase order not found or you have no access to it." : "Could not load the purchase order."}</Alert>
        <Link component={RouterLink} to="/procurement/purchase-orders">Back to purchase orders</Link>
      </Box>
    );
  }
  const p = po.data!;
  const isCreator = me === p.createdBy;
  const canDecide = canApprove && p.status === "SUBMITTED" && me !== p.submittedBy;
  const canCancel = isCreator && canManage && (p.status === "DRAFT" || p.status === "SUBMITTED" || p.status === "APPROVED");

  const run = async (action: PoAction, onError: (m: string) => void) => {
    try {
      await act.mutateAsync(action);
      return true;
    } catch (e) {
      onError(apiMessage(e, "The action failed"));
      return false;
    }
  };

  const closeDecision = () => { setDecision(null); setNote(""); setNoteError(false); setDialogError(null); };
  const confirmDecision = async () => {
    if (decision === "reject" && !note.trim()) {
      setNoteError(true);
      return;
    }
    setDialogError(null);
    const ok = await run(decision === "approve" ? { kind: "approve", note: note.trim() || undefined } : { kind: "reject", note: note.trim() }, setDialogError);
    if (ok) closeDecision();
  };

  return (
    <Box>
      <Link component={RouterLink} to="/procurement/purchase-orders">← Purchase orders</Link>
      <Stack direction="row" sx={{ alignItems: "center", justifyContent: "space-between", mt: 1, mb: 1, flexWrap: "wrap", rowGap: 1 }}>
        <Stack direction="row" spacing={1} sx={{ alignItems: "center" }}>
          <Typography variant="h5">{p.no}</Typography>
          <Chip color={poStatusColor(p.status)} label={titleCase(p.status)} />
        </Stack>
        <Stack direction="row" spacing={1}>
          {isCreator && canManage && p.status === "DRAFT" && <Button variant="contained" onClick={() => void run({ kind: "submit" }, setError)}>Submit for approval</Button>}
          {isCreator && canManage && p.status === "DRAFT" && <Button variant="outlined" onClick={() => setEditOpen(true)}>Edit</Button>}
          {canCancel && <Button color="error" onClick={() => void run({ kind: "cancel" }, setError)}>Cancel purchase order</Button>}
          {canManage && p.status === "PARTIAL" && <Button onClick={() => void run({ kind: "close" }, setError)}>Close purchase order</Button>}
          {canReceive && (p.status === "APPROVED" || p.status === "PARTIAL") && (
            <Button component={RouterLink} to={`/procurement/receipts/new?poId=${p.id}`} variant="contained">Receive goods</Button>
          )}
          {canDecide && <Button variant="contained" onClick={() => setDecision("approve")}>Approve</Button>}
          {canDecide && <Button color="error" variant="outlined" onClick={() => setDecision("reject")}>Reject</Button>}
        </Stack>
      </Stack>
      <Typography color="text.secondary">Supplier: {p.supplierCode}{p.currency ? ` · ${p.currency}` : ""}{p.expectedDate ? ` · expected ${p.expectedDate}` : ""}</Typography>
      {p.note && <Typography color="text.secondary">Note: {p.note}</Typography>}
      {p.decidedAt && <Typography color="text.secondary">Decided {p.decidedAt.slice(0, 10)}{p.decisionNote ? ` – ${p.decisionNote}` : ""}</Typography>}
      {error && <Alert severity="error" sx={{ my: 2 }}>{error}</Alert>}

      <TableContainer component={Paper} sx={{ mt: 2 }}>
        <Table size="small">
          <TableHead><TableRow><TableCell>#</TableCell><TableCell>Item</TableCell><TableCell align="right">Ordered</TableCell><TableCell align="right">Received</TableCell></TableRow></TableHead>
          <TableBody>
            {p.lines.map((l) => (
              <TableRow key={l.id}>
                <TableCell>{l.lineNo}</TableCell>
                <TableCell>{l.itemCode}</TableCell>
                <TableCell align="right">{qtyText(l.qty)} {l.uom}</TableCell>
                <TableCell align="right">{qtyText(l.receivedQty)} {l.uom}</TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      </TableContainer>

      <Dialog open={decision !== null} onClose={closeDecision} fullWidth maxWidth="xs">
        <DialogTitle>{decision === "approve" ? "Approve purchase order" : "Reject purchase order"}</DialogTitle>
        <DialogContent>
          {dialogError && <Alert severity="error" sx={{ mb: 1 }}>{dialogError}</Alert>}
          <TextField autoFocus margin="dense" fullWidth label={decision === "reject" ? "Note (required)" : "Note (optional)"} value={note} onChange={(e) => setNote(e.target.value)}
            error={noteError} helperText={noteError ? "A note is required to reject" : undefined} />
        </DialogContent>
        <DialogActions>
          <Button onClick={closeDecision}>Back</Button>
          <Button variant="contained" color={decision === "reject" ? "error" : "primary"} onClick={() => void confirmDecision()}>
            {decision === "approve" ? "Confirm approve" : "Confirm reject"}
          </Button>
        </DialogActions>
      </Dialog>
      {isCreator && p.status === "DRAFT" && editOpen && <PoFormDialog open onClose={() => setEditOpen(false)} po={p} />}
    </Box>
  );
}
