import { useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Link as RouterLink, useParams } from "react-router-dom";
import {
  Alert, Box, Button, Chip, Link, Paper, Stack, Table, TableBody, TableCell,
  TableHead, TableRow, TextField, Typography,
} from "@mui/material";
import PageSkeleton from "../../components/PageSkeleton";
import { useAuthStore } from "../../store/authStore";
import { qcApi } from "./api";
import { ncrStatusColor } from "./statusColor";

const errorMsg = (e: unknown) =>
  (e as { response?: { data?: { message?: string } } } | null)?.response?.data?.message ?? "The action failed";

export default function NcrDetailPage() {
  const { id = "" } = useParams();
  const qc = useQueryClient();
  const me = useAuthStore((s) => s.profile?.id);
  const canManage = useAuthStore((s) => s.hasPermission("QC_NCR_MANAGE"));
  const canApprove = useAuthStore((s) => s.hasPermission("QC_NCR_APPROVE"));

  const detail = useQuery({ queryKey: ["qc-ncr", id], queryFn: () => qcApi.ncr(id) });
  const [note, setNote] = useState("");
  const [banner, setBanner] = useState<string | null>(null);

  const refresh = () => void qc.invalidateQueries({ queryKey: ["qc-ncr", id] });

  const act = useMutation({
    mutationFn: (kind: "submit" | "approve" | "reject" | "close" | "cancel") => {
      if (kind === "submit") return qcApi.submitNcr(id);
      if (kind === "approve") return qcApi.approveNcr(id, note.trim() || undefined);
      if (kind === "reject") return qcApi.rejectNcr(id, note.trim() || "Rejected");
      if (kind === "close") return qcApi.closeNcr(id, note.trim() || undefined);
      return qcApi.cancelNcr(id, note.trim() || "Cancelled");
    },
    onSuccess: () => {
      setBanner(null);
      setNote("");
      refresh();
    },
    onError: (e) => setBanner(errorMsg(e)),
  });

  const reworkAct = useMutation({
    mutationFn: (p: { kind: "start" | "complete"; rwId: string }) =>
      p.kind === "start" ? qcApi.startRework(p.rwId) : qcApi.completeRework(p.rwId, note.trim() || undefined),
    onSuccess: () => {
      setBanner(null);
      refresh();
    },
    onError: (e) => setBanner(errorMsg(e)),
  });

  const upload = useMutation({
    mutationFn: (file: File) => qcApi.uploadNcrAttachment(id, file),
    onSuccess: refresh,
    onError: (e) => setBanner(errorMsg(e)),
  });

  if (detail.isLoading) return <PageSkeleton />;
  if (detail.isError || !detail.data) {
    return (
      <Box>
        <Alert severity="warning">NCR not found or inaccessible.</Alert>
        <Link component={RouterLink} to="/quality/ncr">Back to NCRs</Link>
      </Box>
    );
  }

  const d = detail.data;
  const canDecide = canApprove && d.status === "SUBMITTED" && me !== d.submittedBy;

  return (
    <Box>
      <Link component={RouterLink} to="/quality/ncr">← NCR & rework</Link>
      <Stack direction="row" spacing={1.5} sx={{ alignItems: "center", mt: 1, mb: 1 }}>
        <Typography variant="h5">{d.no} — {d.title}</Typography>
        <Chip color={ncrStatusColor(d.status)} label={d.status} />
        <Chip variant="outlined" label={d.disposition} />
        {d.lotNo && <Chip variant="outlined" label={`Lot ${d.lotNo}${d.lotStatus ? ` (${d.lotStatus})` : ""}`} />}
      </Stack>
      <Typography color="text.secondary" sx={{ mb: 2 }}>
        Item: {d.itemCode} – {d.itemName} · Qty: {d.qty} {d.uom}
        {d.decisionNote ? ` · Decision note: ${d.decisionNote}` : ""}
      </Typography>

      {banner && <Alert severity="error" sx={{ mb: 2 }}>{banner}</Alert>}

      {(canManage || canDecide) && d.status !== "CLOSED" && d.status !== "CANCELLED" && (
        <Paper sx={{ p: 2, mb: 2 }}>
          <Stack direction={{ xs: "column", sm: "row" }} spacing={1.5} sx={{ alignItems: "center" }}>
            <TextField label="Note / reason" size="small" fullWidth value={note} onChange={(e) => setNote(e.target.value)} />
            {canManage && d.status === "OPEN" && (
              <Button variant="contained" disabled={act.isPending} onClick={() => act.mutate("submit")}>Submit</Button>
            )}
            {canDecide && (
              <>
                <Button variant="contained" color="success" disabled={act.isPending} onClick={() => act.mutate("approve")}>Approve</Button>
                <Button variant="outlined" color="error" disabled={act.isPending} onClick={() => act.mutate("reject")}>Reject</Button>
              </>
            )}
            {canManage && d.status === "APPROVED" && (
              <Button variant="contained" disabled={act.isPending} onClick={() => act.mutate("close")}>Close NCR</Button>
            )}
            {canManage && (d.status === "OPEN" || d.status === "SUBMITTED") && (
              <Button color="error" disabled={act.isPending} onClick={() => act.mutate("cancel")}>Cancel</Button>
            )}
          </Stack>
        </Paper>
      )}

      {d.reworks.length > 0 && (
        <Paper sx={{ p: 2, mb: 2 }}>
          <Typography variant="h6" sx={{ mb: 1 }}>Rework requests</Typography>
          <Table size="small">
            <TableHead>
              <TableRow><TableCell>No</TableCell><TableCell>Qty</TableCell><TableCell>Status</TableCell><TableCell>Instructions</TableCell><TableCell align="right">Actions</TableCell></TableRow>
            </TableHead>
            <TableBody>
              {d.reworks.map((r) => (
                <TableRow key={r.id}>
                  <TableCell>{r.no}</TableCell>
                  <TableCell>{r.qty} {r.uom}</TableCell>
                  <TableCell><Chip size="small" label={r.status} /></TableCell>
                  <TableCell>{r.instructions ?? "–"}</TableCell>
                  <TableCell align="right">
                    {canManage && r.status === "OPEN" && (
                      <Button size="small" onClick={() => reworkAct.mutate({ kind: "start", rwId: r.id })}>Start rework</Button>
                    )}
                    {canManage && r.status === "IN_PROGRESS" && (
                      <Button size="small" onClick={() => reworkAct.mutate({ kind: "complete", rwId: r.id })}>Complete rework</Button>
                    )}
                  </TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        </Paper>
      )}

      <Paper sx={{ p: 2 }}>
        <Stack direction="row" sx={{ justifyContent: "space-between", alignItems: "center", mb: 1 }}>
          <Typography variant="h6">Attachments</Typography>
          {canManage && d.status !== "CLOSED" && d.status !== "CANCELLED" && (
            <Button component="label" variant="outlined" size="small" disabled={upload.isPending}>
              Upload photo / PDF
              <input type="file" hidden accept="image/jpeg,image/png,image/webp,application/pdf"
                onChange={(e) => {
                  const file = e.target.files?.[0];
                  if (file) upload.mutate(file);
                }} />
            </Button>
          )}
        </Stack>
        {d.attachments.length === 0
          ? <Typography variant="body2" color="text.secondary">No attachments.</Typography>
          : d.attachments.map((a) => <Typography key={a.id} variant="body2">{a.fileName} ({Math.ceil(a.sizeBytes / 1024)} KB)</Typography>)}
      </Paper>
    </Box>
  );
}
