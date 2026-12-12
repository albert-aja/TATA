import { useState } from "react";
import { Link as RouterLink, useParams } from "react-router-dom";
import {
  Alert, Box, Button, Chip, Dialog, DialogActions, DialogContent, DialogTitle, Link, Paper, Stack, Table, TableBody, TableCell, TableContainer,
  TableHead, TableRow, TextField, Typography,
} from "@mui/material";
import PageSkeleton from "../../components/PageSkeleton";
import { useAuthStore } from "../../store/authStore";
import ExecutionDialog from "./ExecutionDialog";
import OutputDialog from "./OutputDialog";
import WorkOrderFormDialog from "./WorkOrderFormDialog";
import { useGenealogy, useMovements, useWorkOrder, useWorkOrderAction } from "./hooks";
import { woColor, woLabel } from "./statusColor";

const httpStatus = (e: unknown) => (e as { response?: { status?: number } } | null)?.response?.status;
const message = (e: unknown) => (e as { response?: { data?: { message?: string } } } | null)?.response?.data?.message ?? "The action failed";
const num = (n: number) => Number(n).toLocaleString("en-US", { maximumFractionDigits: 4 });

type Reasoned = "hold" | "cancel" | null;

export default function WorkOrderDetailPage() {
  const { id = "" } = useParams();
  const wo = useWorkOrder(id);
  const act = useWorkOrderAction(id);
  const canManage = useAuthStore((s) => s.hasPermission("WO_MANAGE"));
  const canRelease = useAuthStore((s) => s.hasPermission("WO_RELEASE"));
  const canExecute = useAuthStore((s) => s.hasPermission("WO_EXECUTE"));
  const movements = useMovements(id);
  const genealogy = useGenealogy(id);
  const [execMode, setExecMode] = useState<"issues" | "returns" | "consumptions" | "scraps" | null>(null);
  const [outputOpen, setOutputOpen] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [reasoned, setReasoned] = useState<Reasoned>(null);
  const [reason, setReason] = useState("");
  const [reasonError, setReasonError] = useState(false);
  const [editOpen, setEditOpen] = useState(false);

  if (wo.isLoading) return <PageSkeleton />;
  if (wo.isError || !wo.data) {
    return (
      <Box>
        <Alert severity="warning">{httpStatus(wo.error) === 404 ? "Work order not found or you have no access to it." : "Could not load the work order."}</Alert>
        <Link component={RouterLink} to="/work-orders">Back to work orders</Link>
      </Box>
    );
  }
  const w = wo.data;
  const open = w.status === "DRAFT" || w.status === "RELEASED" || w.status === "ON_HOLD";
  const executing = w.status === "RELEASED" || w.status === "IN_PROGRESS";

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

  const confirmReason = async () => {
    if (!reason.trim()) {
      setReasonError(true);
      return;
    }
    const ok = await run({ kind: reasoned as "hold" | "cancel", reason: reason.trim() });
    if (ok) setReasoned(null);
    setReason("");
    setReasonError(false);
  };

  return (
    <Box>
      <Link component={RouterLink} to="/work-orders">← Work orders</Link>
      <Stack direction="row" sx={{ alignItems: "center", justifyContent: "space-between", mt: 1, mb: 1 }}>
        <Stack direction="row" spacing={1} sx={{ alignItems: "center" }}>
          <Typography variant="h5">{w.no}</Typography>
          <Chip color={woColor(w.status)} label={woLabel(w.status)} />
        </Stack>
        <Stack direction="row" spacing={1}>
          {canRelease && w.status === "DRAFT" && <Button variant="contained" onClick={() => void run({ kind: "release" })}>Release</Button>}
          {canManage && w.status === "DRAFT" && <Button variant="outlined" onClick={() => setEditOpen(true)}>Edit</Button>}
          {canManage && (w.status === "RELEASED" || w.status === "IN_PROGRESS") && <Button variant="outlined" onClick={() => setReasoned("hold")}>Put on hold</Button>}
          {canExecute && w.status === "IN_PROGRESS" && <Button variant="contained" onClick={() => void run({ kind: "complete" })}>Complete</Button>}
          {canManage && w.status === "ON_HOLD" && <Button variant="contained" onClick={() => void run({ kind: "resume" })}>Resume</Button>}
          {canManage && open && <Button color="error" onClick={() => setReasoned("cancel")}>Cancel work order</Button>}
        </Stack>
      </Stack>
      <Typography gutterBottom>{w.itemCode} – {w.itemName}: {num(w.plannedQty)} {w.uom}{w.plannedStart ? `, ${w.plannedStart}` : ""}{w.plannedEnd ? ` to ${w.plannedEnd}` : ""}, priority {w.priority}</Typography>
      {w.statusReason && <Typography color="text.secondary" gutterBottom>Reason: {w.statusReason}</Typography>}
      {w.status === "DRAFT" && <Alert severity="info" sx={{ my: 1 }}>Material requirements and operations are frozen from the approved BOM and routing when the order is released.</Alert>}
      {error && <Alert severity="error" sx={{ my: 2 }}>{error}</Alert>}

      {canExecute && executing && (
        <Stack direction="row" spacing={1} sx={{ my: 2, flexWrap: "wrap" }}>
          <Button variant="outlined" onClick={() => setExecMode("issues")}>Issue material</Button>
          <Button variant="outlined" onClick={() => setExecMode("returns")}>Return material</Button>
          <Button variant="outlined" onClick={() => setExecMode("consumptions")}>Record consumption</Button>
          <Button variant="outlined" onClick={() => setExecMode("scraps")}>Record scrap</Button>
          <Button variant="outlined" onClick={() => setOutputOpen(true)}>Record output</Button>
        </Stack>
      )}
      {w.completedBaseQty > 0 && <Typography color="text.secondary" gutterBottom>Output so far: {num(w.completedBaseQty)} of {num(w.plannedBaseQty)}</Typography>}

      {w.requirements.length > 0 && (
        <>
          <Typography variant="subtitle1" sx={{ mt: 2 }} gutterBottom>Material requirements</Typography>
          <TableContainer component={Paper}>
            <Table size="small">
              <TableHead>
                <TableRow><TableCell>#</TableCell><TableCell>Component</TableCell><TableCell align="right">Required</TableCell><TableCell align="right">Issued</TableCell><TableCell align="right">Consumed</TableCell><TableCell align="right">Returned</TableCell><TableCell align="right">Scrapped</TableCell><TableCell>Issue</TableCell><TableCell>Optional</TableCell></TableRow>
              </TableHead>
              <TableBody>
                {w.requirements.map((r) => (
                  <TableRow key={r.lineNo}>
                    <TableCell>{r.lineNo}</TableCell>
                    <TableCell>{r.componentCode} – {r.componentName}</TableCell>
                    <TableCell align="right">{num(r.requiredQty)} {r.uom}</TableCell>
                    <TableCell align="right">{num(r.issuedQty)}</TableCell>
                    <TableCell align="right">{num(r.consumedQty)}</TableCell>
                    <TableCell align="right">{num(r.returnedQty)}</TableCell>
                    <TableCell align="right">{num(r.scrappedQty)}</TableCell>
                    <TableCell>{r.issueMethod === "BACKFLUSH" ? "Backflush" : "Manual"}</TableCell>
                    <TableCell>{r.optional ? "Yes" : "No"}</TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          </TableContainer>
        </>
      )}

      {w.operations.length > 0 && (
        <>
          <Typography variant="subtitle1" sx={{ mt: 3 }} gutterBottom>Operations</Typography>
          <TableContainer component={Paper}>
            <Table size="small">
              <TableHead>
                <TableRow><TableCell>Seq</TableCell><TableCell>Operation</TableCell><TableCell>Workstation</TableCell><TableCell align="right">Planned (min)</TableCell><TableCell>QC</TableCell><TableCell>Status</TableCell></TableRow>
              </TableHead>
              <TableBody>
                {w.operations.map((o) => (
                  <TableRow key={o.seq}>
                    <TableCell>{o.seq}</TableCell>
                    <TableCell>{o.name}</TableCell>
                    <TableCell>{o.workstationCode ?? <Chip size="small" color="warning" label={`No ${o.workstationType} assigned`} />}</TableCell>
                    <TableCell align="right">{num(o.plannedMinutes)}</TableCell>
                    <TableCell>{o.qcRequired ? "Yes" : "No"}</TableCell>
                    <TableCell>{woLabel(o.status)}</TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          </TableContainer>
        </>
      )}

      <Typography variant="subtitle1" sx={{ mt: 3 }} gutterBottom>History</Typography>
      <TableContainer component={Paper}>
        <Table size="small">
          <TableHead><TableRow><TableCell>When</TableCell><TableCell>From</TableCell><TableCell>To</TableCell><TableCell>Reason</TableCell></TableRow></TableHead>
          <TableBody>
            {w.history.map((h, i) => (
              <TableRow key={i}>
                <TableCell>{h.changedAt.slice(0, 16).replace("T", " ")}</TableCell>
                <TableCell>{h.fromStatus ? woLabel(h.fromStatus) : "–"}</TableCell>
                <TableCell>{woLabel(h.toStatus)}</TableCell>
                <TableCell>{h.reason ?? "–"}</TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      </TableContainer>

      {(movements.data?.length ?? 0) > 0 && (
        <>
          <Typography variant="subtitle1" sx={{ mt: 3 }} gutterBottom>Movements</Typography>
          <TableContainer component={Paper}>
            <Table size="small">
              <TableHead><TableRow><TableCell>Document</TableCell><TableCell>Type</TableCell><TableCell>Item</TableCell><TableCell>Lot</TableCell><TableCell align="right">Qty</TableCell><TableCell>Reason</TableCell></TableRow></TableHead>
              <TableBody>
                {movements.data!.map((m) => (
                  <TableRow key={m.id}>
                    <TableCell>{m.docNo}</TableCell>
                    <TableCell>{woLabel(m.kind)}</TableCell>
                    <TableCell>{m.itemCode}</TableCell>
                    <TableCell>{m.lotNo ?? "–"}</TableCell>
                    <TableCell align="right">{num(m.qty)} {m.uom}</TableCell>
                    <TableCell>{m.reasonCode ?? "–"}</TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          </TableContainer>
        </>
      )}

      {genealogy.data && (genealogy.data.inputs.length > 0 || genealogy.data.outputs.length > 0) && (
        <Paper sx={{ p: 2, mt: 3 }} aria-label="Genealogy">
          <Typography variant="subtitle1" gutterBottom>Genealogy</Typography>
          {genealogy.data.inputs.map((i) => (
            <Typography key={`${i.componentItemId}-${i.lotId ?? "none"}`} variant="body2">
              In: {i.componentCode}{i.lotNo ? ` lot ${i.lotNo}` : ""} – issued {num(i.issuedQty)}, consumed {num(i.consumedQty)}, returned {num(i.returnedQty)}, scrapped {num(i.scrappedQty)}
            </Typography>
          ))}
          {genealogy.data.outputs.map((o) => (
            <Typography key={`${o.itemId}-${o.lotId ?? "none"}`} variant="body2">Out: {o.itemCode}{o.lotNo ? ` lot ${o.lotNo}` : ""} – {num(o.qty)}</Typography>
          ))}
        </Paper>
      )}

      <Dialog open={reasoned !== null} onClose={() => setReasoned(null)} fullWidth maxWidth="xs">
        <DialogTitle>{reasoned === "hold" ? "Put work order on hold" : "Cancel work order"}</DialogTitle>
        <DialogContent>
          <TextField autoFocus margin="dense" fullWidth label="Reason (required)" value={reason} onChange={(e) => setReason(e.target.value)}
            error={reasonError} helperText={reasonError ? "A reason is required" : undefined} />
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setReasoned(null)}>Back</Button>
          <Button variant="contained" color={reasoned === "cancel" ? "error" : "primary"} onClick={() => void confirmReason()}>
            {reasoned === "hold" ? "Confirm hold" : "Confirm cancel"}
          </Button>
        </DialogActions>
      </Dialog>
      {canExecute && execMode && <ExecutionDialog open onClose={() => setExecMode(null)} mode={execMode} workOrder={w} genealogy={genealogy.data} />}
      {canExecute && outputOpen && <OutputDialog open onClose={() => setOutputOpen(false)} workOrder={w} />}
      {canManage && w.status === "DRAFT" && editOpen && <WorkOrderFormDialog open onClose={() => setEditOpen(false)} workOrder={w} />}
    </Box>
  );
}
