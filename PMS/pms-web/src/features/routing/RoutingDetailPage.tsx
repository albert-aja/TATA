import { useState } from "react";
import { Link as RouterLink, useNavigate, useParams } from "react-router-dom";
import {
  Alert, Box, Button, Chip, Dialog, DialogActions, DialogContent, DialogTitle, Link, Paper, Stack, Table, TableBody, TableCell, TableContainer,
  TableHead, TableRow, TextField, Typography,
} from "@mui/material";
import PageSkeleton from "../../components/PageSkeleton";
import { useAuthStore } from "../../store/authStore";
import { versionColor, versionLabel } from "../bom/statusColor";
import AssignmentPanel from "./AssignmentPanel";
import RoutingEditorDialog from "./RoutingEditorDialog";
import { useNewRoutingVersion, useRouting, useRoutingAction, useRoutingVersion } from "./hooks";

const httpStatus = (e: unknown) => (e as { response?: { status?: number } } | null)?.response?.status;
const message = (e: unknown) => (e as { response?: { data?: { message?: string } } } | null)?.response?.data?.message ?? "The action failed";
const num = (n: number) => Number(n).toLocaleString("en-US", { maximumFractionDigits: 4 });

type Decision = "approve" | "reject" | "retire" | null;

export default function RoutingDetailPage() {
  const { id = "" } = useParams();
  const navigate = useNavigate();
  const routing = useRouting(id);
  const me = useAuthStore((s) => s.profile?.id);
  const canManage = useAuthStore((s) => s.hasOrgWide("ROUTING_MANAGE"));
  const canApprove = useAuthStore((s) => s.hasOrgWide("ROUTING_APPROVE"));
  const canAssign = useAuthStore((s) => s.hasPermission("ROUTING_ASSIGN"));
  const newVersion = useNewRoutingVersion(id);

  const [picked, setPicked] = useState<number | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [decision, setDecision] = useState<Decision>(null);
  const [note, setNote] = useState("");
  const [noteError, setNoteError] = useState(false);
  const [editOpen, setEditOpen] = useState(false);

  const versions = routing.data?.versions ?? [];
  const shownNo = picked ?? routing.data?.currentVersionNo ?? versions[0]?.versionNo ?? null;
  const version = useRoutingVersion(id, shownNo);
  const act = useRoutingAction(id, shownNo ?? 0);

  if (routing.isLoading) return <PageSkeleton />;
  if (routing.isError || !routing.data) {
    return (
      <Box>
        <Alert severity="warning">{httpStatus(routing.error) === 404 ? "Routing not found." : "Could not load the routing."}</Alert>
        <Link component={RouterLink} to="/routing">Back to routings</Link>
      </Box>
    );
  }
  const r = routing.data;
  const v = version.data;
  const isAuthor = !!v && me === v.createdBy;
  const hasOpen = versions.some((x) => x.status === "DRAFT" || x.status === "IN_REVIEW");
  const canDecide = !!v && canApprove && v.status === "IN_REVIEW" && me !== v.submittedBy;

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
    const text = note.trim();
    const ok = await run(decision === "approve" ? { kind: "approve", note: text || undefined } : decision === "retire" ? { kind: "retire", note: text || undefined } : { kind: "reject", note: text });
    if (ok) setDecision(null);
    setNote("");
    setNoteError(false);
  };

  const discard = async () => {
    if (await run({ kind: "discard" })) {
      if (versions.length === 1) void navigate("/routing");
      else setPicked(null);
    }
  };

  const startNewVersion = async () => {
    setError(null);
    try {
      const created = await newVersion.mutateAsync();
      setPicked(created.versionNo);
    } catch (e) {
      setError(message(e));
    }
  };

  return (
    <Box>
      <Link component={RouterLink} to="/routing">← Routings</Link>
      <Stack direction="row" sx={{ alignItems: "center", justifyContent: "space-between", mt: 1, mb: 1 }}>
        <Typography variant="h5">{r.itemCode} – {r.itemName}</Typography>
        {canManage && !hasOpen && <Button variant="outlined" onClick={() => void startNewVersion()}>New version</Button>}
      </Stack>

      <Stack direction="row" spacing={1} sx={{ mb: 2, flexWrap: "wrap" }}>
        {versions.map((x) => (
          <Chip key={x.id} clickable variant={x.versionNo === shownNo ? "filled" : "outlined"} color={versionColor(x.status)}
            label={`v${x.versionNo} ${versionLabel(x.status)}`} onClick={() => { setPicked(x.versionNo); setError(null); }} />
        ))}
      </Stack>

      {error && <Alert severity="error" sx={{ mb: 2 }}>{error}</Alert>}
      {version.isLoading && <PageSkeleton />}
      {v && (
        <>
          <Stack direction="row" sx={{ alignItems: "center", justifyContent: "space-between", mb: 1 }}>
            <Typography color="text.secondary">Version {v.versionNo}{v.changeNote ? ` – ${v.changeNote}` : ""}</Typography>
            <Stack direction="row" spacing={1}>
              {canManage && isAuthor && v.status === "DRAFT" && <Button variant="contained" onClick={() => void run({ kind: "submit" })}>Submit for review</Button>}
              {canManage && isAuthor && v.status === "DRAFT" && <Button variant="outlined" onClick={() => setEditOpen(true)}>Edit draft</Button>}
              {canManage && isAuthor && v.status === "DRAFT" && <Button color="error" onClick={() => void discard()}>Discard draft</Button>}
              {canDecide && <Button variant="contained" onClick={() => setDecision("approve")}>Approve</Button>}
              {canDecide && <Button color="error" variant="outlined" onClick={() => setDecision("reject")}>Reject</Button>}
              {canApprove && v.status === "APPROVED" && <Button color="error" variant="outlined" onClick={() => setDecision("retire")}>Retire</Button>}
            </Stack>
          </Stack>
          {v.decisionNote && <Typography color="text.secondary" gutterBottom>Decision note: {v.decisionNote}</Typography>}

          <TableContainer component={Paper}>
            <Table size="small">
              <TableHead>
                <TableRow><TableCell>Seq</TableCell><TableCell>Operation</TableCell><TableCell>Workstation type</TableCell><TableCell align="right">Setup (min)</TableCell><TableCell align="right">Run (min/unit)</TableCell><TableCell>QC</TableCell></TableRow>
              </TableHead>
              <TableBody>
                {v.operations.map((o) => (
                  <TableRow key={o.seq}>
                    <TableCell>{o.seq}</TableCell>
                    <TableCell>{o.name}</TableCell>
                    <TableCell>{o.workstationType}</TableCell>
                    <TableCell align="right">{num(o.setupMin)}</TableCell>
                    <TableCell align="right">{num(o.runMinPerUnit)}</TableCell>
                    <TableCell>{o.qcRequired ? "Yes" : "No"}</TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          </TableContainer>

          {v.status === "APPROVED" && <AssignmentPanel routingId={id} version={v} canAssign={canAssign} />}
        </>
      )}

      <Dialog open={decision !== null} onClose={() => setDecision(null)} fullWidth maxWidth="xs">
        <DialogTitle>{decision === "approve" ? "Approve version" : decision === "reject" ? "Reject version" : "Retire version"}</DialogTitle>
        <DialogContent>
          <TextField autoFocus margin="dense" fullWidth label={decision === "reject" ? "Note (required)" : "Note (optional)"} value={note} onChange={(e) => setNote(e.target.value)}
            error={noteError} helperText={noteError ? "A note is required to reject" : undefined} />
          {decision === "approve" && <Typography variant="body2" color="text.secondary" sx={{ mt: 1 }}>Approving freezes this version and supersedes the current one.</Typography>}
          {decision === "retire" && <Typography variant="body2" color="text.secondary" sx={{ mt: 1 }}>The product will have no approved routing until a new version is approved.</Typography>}
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setDecision(null)}>Back</Button>
          <Button variant="contained" color={decision === "approve" ? "primary" : "error"} onClick={() => void confirmDecision()}>
            {decision === "approve" ? "Confirm approve" : decision === "reject" ? "Confirm reject" : "Confirm retire"}
          </Button>
        </DialogActions>
      </Dialog>
      {v && isAuthor && v.status === "DRAFT" && editOpen && <RoutingEditorDialog open onClose={() => setEditOpen(false)} routingId={id} version={v} />}
    </Box>
  );
}
