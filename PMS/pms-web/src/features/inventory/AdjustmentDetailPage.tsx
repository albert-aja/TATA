import { useState } from "react";
import { Link as RouterLink, useParams } from "react-router-dom";
import {
  Alert, Box, Button, Chip, Dialog, DialogActions, DialogContent, DialogTitle, Link, Paper, Stack, Table, TableBody, TableCell, TableContainer,
  TableHead, TableRow, TextField, Typography,
} from "@mui/material";
import PageSkeleton from "../../components/PageSkeleton";
import { useAuthStore } from "../../store/authStore";
import AdjustmentFormDialog from "./AdjustmentFormDialog";
import { useAdjustment, useAdjustmentAction } from "./hooks";
import { statusColor } from "./statusColor";

const httpStatus = (e: unknown) => (e as { response?: { status?: number } } | null)?.response?.status;
const message = (e: unknown) => (e as { response?: { data?: { message?: string } } } | null)?.response?.data?.message ?? "The action failed";
const signed = (n: number) => `${n > 0 ? "+" : ""}${Number(n).toLocaleString("en-US", { maximumFractionDigits: 4 })}`;

export default function AdjustmentDetailPage() {
  const { id = "" } = useParams();
  const adj = useAdjustment(id);
  const act = useAdjustmentAction(id);
  const me = useAuthStore((s) => s.profile?.id);
  const canApprove = useAuthStore((s) => s.hasPermission("INV_ADJUST_APPROVE"));
  const [error, setError] = useState<string | null>(null);
  const [decision, setDecision] = useState<"approve" | "reject" | null>(null);
  const [note, setNote] = useState("");
  const [noteError, setNoteError] = useState(false);
  const [editOpen, setEditOpen] = useState(false);

  if (adj.isLoading) return <PageSkeleton />;
  if (adj.isError) {
    return (
      <Box>
        <Alert severity="warning">{httpStatus(adj.error) === 404 ? "Adjustment not found or you have no access to it." : "Could not load the adjustment."}</Alert>
        <Link component={RouterLink} to="/warehouse/adjustments">Back to adjustments</Link>
      </Box>
    );
  }
  const a = adj.data!;
  const isCreator = me === a.createdBy;
  const canDecide = canApprove && a.status === "SUBMITTED" && me !== a.submittedBy;

  const run = async (action: Parameters<typeof act.mutateAsync>[0]) => {
    setError(null);
    try {
      await act.mutateAsync(action);
      return true;
    } catch (e) {
      setError(message(e));
      return false;
    }
  };

  const confirmDecision = async () => {
    if (decision === "reject" && !note.trim()) {
      setNoteError(true);
      return;
    }
    const ok = await run(decision === "approve" ? { kind: "approve", note: note.trim() || undefined } : { kind: "reject", note: note.trim() });
    if (ok || decision) {
      setDecision(null);
      setNote("");
      setNoteError(false);
    }
  };

  return (
    <Box>
      <Link component={RouterLink} to="/warehouse/adjustments">← Adjustments</Link>
      <Stack direction="row" sx={{ alignItems: "center", justifyContent: "space-between", mt: 1, mb: 1 }}>
        <Stack direction="row" spacing={1} sx={{ alignItems: "center" }}>
          <Typography variant="h5">{a.no}</Typography>
          <Chip color={statusColor(a.status)} label={a.status.charAt(0) + a.status.slice(1).toLowerCase()} />
        </Stack>
        <Stack direction="row" spacing={1}>
          {isCreator && a.status === "DRAFT" && <Button variant="contained" onClick={() => void run({ kind: "submit" })}>Submit for approval</Button>}
          {isCreator && a.status === "DRAFT" && <Button variant="outlined" onClick={() => setEditOpen(true)}>Edit</Button>}
          {isCreator && (a.status === "DRAFT" || a.status === "SUBMITTED") && <Button color="error" onClick={() => void run({ kind: "cancel" })}>Cancel adjustment</Button>}
          {canDecide && <Button variant="contained" onClick={() => setDecision("approve")}>Approve</Button>}
          {canDecide && <Button color="error" variant="outlined" onClick={() => setDecision("reject")}>Reject</Button>}
        </Stack>
      </Stack>
      <Typography color="text.secondary" gutterBottom>Reason: {a.reason}</Typography>
      {a.decidedAt && (
        <Typography color="text.secondary" gutterBottom>
          Decided {a.decidedAt.slice(0, 10)}{a.decisionNote ? ` – ${a.decisionNote}` : ""}
        </Typography>
      )}
      {error && <Alert severity="error" sx={{ my: 2 }}>{error}</Alert>}

      <TableContainer component={Paper} sx={{ mt: 2 }}>
        <Table size="small">
          <TableHead><TableRow><TableCell>#</TableCell><TableCell>Item</TableCell><TableCell>Lot</TableCell><TableCell>Serials</TableCell><TableCell align="right">Quantity</TableCell></TableRow></TableHead>
          <TableBody>
            {a.lines.map((l) => (
              <TableRow key={l.lineNo}>
                <TableCell>{l.lineNo}</TableCell>
                <TableCell>{l.itemCode}</TableCell>
                <TableCell>{l.lotNo ?? "–"}</TableCell>
                <TableCell>{l.serials.length ? l.serials.join(", ") : "–"}</TableCell>
                <TableCell align="right">{signed(l.qtyDelta)} {l.uom}</TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      </TableContainer>

      <Dialog open={decision !== null} onClose={() => setDecision(null)} fullWidth maxWidth="xs">
        <DialogTitle>{decision === "approve" ? "Approve adjustment" : "Reject adjustment"}</DialogTitle>
        <DialogContent>
          <TextField autoFocus margin="dense" fullWidth label={decision === "reject" ? "Note (required)" : "Note (optional)"} value={note} onChange={(e) => setNote(e.target.value)}
            error={noteError} helperText={noteError ? "A note is required to reject" : undefined} />
          {decision === "approve" && <Typography variant="body2" color="text.secondary" sx={{ mt: 1 }}>Approving posts every line to the stock ledger.</Typography>}
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setDecision(null)}>Back</Button>
          <Button variant="contained" color={decision === "reject" ? "error" : "primary"} onClick={() => void confirmDecision()}>
            {decision === "approve" ? "Confirm approve" : "Confirm reject"}
          </Button>
        </DialogActions>
      </Dialog>
      {isCreator && a.status === "DRAFT" && editOpen && <AdjustmentFormDialog open onClose={() => setEditOpen(false)} adjustment={a} />}
    </Box>
  );
}
