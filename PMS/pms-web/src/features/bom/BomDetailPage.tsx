import { useState } from "react";
import { Link as RouterLink, useNavigate, useParams } from "react-router-dom";
import {
  Alert, Box, Button, Chip, Dialog, DialogActions, DialogContent, DialogTitle, Link, MenuItem, Paper, Stack, Table, TableBody, TableCell, TableContainer,
  TableHead, TableRow, TextField, Typography,
} from "@mui/material";
import PageSkeleton from "../../components/PageSkeleton";
import { useAuthStore } from "../../store/authStore";
import BomEditorDialog from "./BomEditorDialog";
import { useBom, useBomAction, useBomDiff, useBomVersion, useNewBomVersion } from "./hooks";
import { versionColor, versionLabel } from "./statusColor";
import type { BomLine } from "./types";

const httpStatus = (e: unknown) => (e as { response?: { status?: number } } | null)?.response?.status;
const message = (e: unknown) => (e as { response?: { data?: { message?: string } } } | null)?.response?.data?.message ?? "The action failed";
const num = (n: number) => Number(n).toLocaleString("en-US", { maximumFractionDigits: 6 });
const describe = (l: BomLine) => `${num(l.qtyPerBase)} ${l.uom}, scrap ${num(l.scrapPct)}%`;

type Decision = "approve" | "reject" | "retire" | null;

export default function BomDetailPage() {
  const { id = "" } = useParams();
  const navigate = useNavigate();
  const bom = useBom(id);
  const me = useAuthStore((s) => s.profile?.id);
  const canManage = useAuthStore((s) => s.hasOrgWide("BOM_MANAGE"));
  const canApprove = useAuthStore((s) => s.hasOrgWide("BOM_APPROVE"));
  const newVersion = useNewBomVersion(id);

  const [picked, setPicked] = useState<number | null>(null);
  const [compareWith, setCompareWith] = useState<number | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [decision, setDecision] = useState<Decision>(null);
  const [note, setNote] = useState("");
  const [noteError, setNoteError] = useState(false);
  const [editOpen, setEditOpen] = useState(false);

  const versions = bom.data?.versions ?? [];
  const shownNo = picked ?? bom.data?.currentVersionNo ?? versions[0]?.versionNo ?? null;
  const version = useBomVersion(id, shownNo);
  const act = useBomAction(id, shownNo ?? 0);
  const diff = useBomDiff(id, compareWith, shownNo);

  if (bom.isLoading) return <PageSkeleton />;
  if (bom.isError || !bom.data) {
    return (
      <Box>
        <Alert severity="warning">{httpStatus(bom.error) === 404 ? "BOM not found." : "Could not load the BOM."}</Alert>
        <Link component={RouterLink} to="/bom">Back to bills of material</Link>
      </Box>
    );
  }
  const b = bom.data;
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
      if (versions.length === 1) void navigate("/bom");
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
      <Link component={RouterLink} to="/bom">← Bills of material</Link>
      <Stack direction="row" sx={{ alignItems: "center", justifyContent: "space-between", mt: 1, mb: 1 }}>
        <Typography variant="h5">{b.itemCode} – {b.itemName}</Typography>
        {canManage && !hasOpen && <Button variant="outlined" onClick={() => void startNewVersion()}>New version</Button>}
      </Stack>

      <Stack direction="row" spacing={1} sx={{ mb: 2, flexWrap: "wrap" }}>
        {versions.map((x) => (
          <Chip key={x.id} clickable variant={x.versionNo === shownNo ? "filled" : "outlined"} color={versionColor(x.status)}
            label={`v${x.versionNo} ${versionLabel(x.status)}`} onClick={() => { setPicked(x.versionNo); setCompareWith(null); setError(null); }} />
        ))}
      </Stack>

      {error && <Alert severity="error" sx={{ mb: 2 }}>{error}</Alert>}
      {version.isLoading && <PageSkeleton />}
      {v && (
        <>
          <Stack direction="row" sx={{ alignItems: "center", justifyContent: "space-between", mb: 1 }}>
            <Typography color="text.secondary">
              Version {v.versionNo}: makes {num(v.baseQty)} {v.baseUom}, yield {num(v.yieldPct)}%{v.changeNote ? ` – ${v.changeNote}` : ""}
            </Typography>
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
                <TableRow><TableCell>#</TableCell><TableCell>Component</TableCell><TableCell align="right">Quantity</TableCell><TableCell align="right">Scrap %</TableCell><TableCell>Issue</TableCell><TableCell>Optional</TableCell></TableRow>
              </TableHead>
              <TableBody>
                {v.lines.map((l) => (
                  <TableRow key={l.lineNo}>
                    <TableCell>{l.lineNo}</TableCell>
                    <TableCell>{l.componentCode} – {l.componentName}</TableCell>
                    <TableCell align="right">{num(l.qtyPerBase)} {l.uom}</TableCell>
                    <TableCell align="right">{num(l.scrapPct)}</TableCell>
                    <TableCell>{l.issueMethod === "BACKFLUSH" ? "Backflush" : "Manual"}</TableCell>
                    <TableCell>{l.optional ? "Yes" : "No"}</TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          </TableContainer>

          {versions.length > 1 && (
            <Box sx={{ mt: 3 }}>
              <TextField select size="small" label="Compare with version" value={compareWith ?? ""} sx={{ minWidth: 220 }}
                onChange={(e) => setCompareWith(e.target.value === "" ? null : Number(e.target.value))}>
                <MenuItem value="">None</MenuItem>
                {versions.filter((x) => x.versionNo !== v.versionNo).map((x) => <MenuItem key={x.id} value={x.versionNo}>Version {x.versionNo}</MenuItem>)}
              </TextField>
              {diff.data && (
                <Paper sx={{ p: 2, mt: 2 }} aria-label="Version differences">
                  <Typography variant="subtitle2" gutterBottom>Changes from v{diff.data.fromVersionNo} to v{diff.data.toVersionNo}</Typography>
                  {diff.data.headerChanged && <Typography>Base quantity, unit or yield changed.</Typography>}
                  {diff.data.added.map((l) => <Typography key={`a${l.componentItemId}`} color="success.main">Added {l.componentCode}: {describe(l)}</Typography>)}
                  {diff.data.removed.map((l) => <Typography key={`r${l.componentItemId}`} color="error.main">Removed {l.componentCode}: {describe(l)}</Typography>)}
                  {diff.data.changed.map((c) => <Typography key={`c${c.componentItemId}`}>Changed {c.componentCode}: {describe(c.before)} → {describe(c.after)}</Typography>)}
                  {!diff.data.headerChanged && diff.data.added.length + diff.data.removed.length + diff.data.changed.length === 0 && <Typography>No differences.</Typography>}
                </Paper>
              )}
            </Box>
          )}
        </>
      )}

      <Dialog open={decision !== null} onClose={() => setDecision(null)} fullWidth maxWidth="xs">
        <DialogTitle>{decision === "approve" ? "Approve version" : decision === "reject" ? "Reject version" : "Retire version"}</DialogTitle>
        <DialogContent>
          <TextField autoFocus margin="dense" fullWidth label={decision === "reject" ? "Note (required)" : "Note (optional)"} value={note} onChange={(e) => setNote(e.target.value)}
            error={noteError} helperText={noteError ? "A note is required to reject" : undefined} />
          {decision === "approve" && <Typography variant="body2" color="text.secondary" sx={{ mt: 1 }}>Approving freezes this version and supersedes the current one.</Typography>}
          {decision === "retire" && <Typography variant="body2" color="text.secondary" sx={{ mt: 1 }}>The product will have no approved BOM until a new version is approved.</Typography>}
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setDecision(null)}>Back</Button>
          <Button variant="contained" color={decision === "approve" ? "primary" : "error"} onClick={() => void confirmDecision()}>
            {decision === "approve" ? "Confirm approve" : decision === "reject" ? "Confirm reject" : "Confirm retire"}
          </Button>
        </DialogActions>
      </Dialog>
      {v && isAuthor && v.status === "DRAFT" && editOpen && <BomEditorDialog open onClose={() => setEditOpen(false)} bomId={id} version={v} />}
    </Box>
  );
}
