import { useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Link as RouterLink, useParams } from "react-router-dom";
import {
  Alert, Box, Button, Chip, Link, MenuItem, Paper, Stack, Table, TableBody,
  TableCell, TableHead, TableRow, TextField, Typography,
} from "@mui/material";
import PageSkeleton from "../../components/PageSkeleton";
import { useAuthStore } from "../../store/authStore";
import { qcApi } from "./api";
import { recallStatusColor, severityColor } from "./statusColor";
import type { RecallFindingStatus, RecallSubjectType } from "./types";

const errorMsg = (e: unknown) =>
  (e as { response?: { data?: { message?: string } } } | null)?.response?.data?.message ?? "The action failed";

export default function RecallDetailPage() {
  const { id = "" } = useParams();
  const qc = useQueryClient();
  const canManage = useAuthStore((s) => s.hasPermission("QC_RECALL_MANAGE"));

  const detail = useQuery({ queryKey: ["qc-recall", id], queryFn: () => qcApi.recall(id) });
  const [subType, setSubType] = useState<RecallSubjectType>("LOT");
  const [subId, setSubId] = useState("");
  const [note, setNote] = useState("");
  const [banner, setBanner] = useState<string | null>(null);

  const refresh = () => void qc.invalidateQueries({ queryKey: ["qc-recall", id] });

  const act = useMutation({
    mutationFn: (kind: "addSubject" | "trace" | "quarantine" | "close") => {
      if (kind === "addSubject") return qcApi.addRecallSubject(id, subType, subId.trim());
      if (kind === "trace") return qcApi.traceRecall(id);
      if (kind === "quarantine") return qcApi.quarantineRecall(id, note.trim() || undefined);
      return qcApi.closeRecall(id, note.trim() || "Recall closed");
    },
    onSuccess: () => {
      setBanner(null);
      setSubId("");
      refresh();
    },
    onError: (e) => setBanner(errorMsg(e)),
  });

  const updateFinding = useMutation({
    mutationFn: (p: { fid: string; status: RecallFindingStatus }) => qcApi.updateRecallFinding(id, p.fid, p.status),
    onSuccess: refresh,
    onError: (e) => setBanner(errorMsg(e)),
  });

  if (detail.isLoading) return <PageSkeleton />;
  if (detail.isError || !detail.data) {
    return (
      <Box>
        <Alert severity="warning">Recall not found or inaccessible.</Alert>
        <Link component={RouterLink} to="/quality/recalls">Back to recalls</Link>
      </Box>
    );
  }

  const d = detail.data;
  const openEdit = canManage && d.status !== "CLOSED";

  return (
    <Box>
      <Link component={RouterLink} to="/quality/recalls">← Recalls</Link>
      <Stack direction="row" spacing={1.5} sx={{ alignItems: "center", mt: 1, mb: 1 }}>
        <Typography variant="h5">{d.no}</Typography>
        <Chip color={recallStatusColor(d.status)} label={d.status} />
        <Chip color={severityColor(d.severity)} label={d.severity} />
      </Stack>
      <Typography color="text.secondary" sx={{ mb: 2 }}>
        Reason: {d.reason}
        {d.scopeDescription ? ` · ${d.scopeDescription}` : ""}
      </Typography>

      {banner && <Alert severity="error" sx={{ mb: 2 }}>{banner}</Alert>}

      {openEdit && (
        <Paper sx={{ p: 2, mb: 2 }}>
          <Stack spacing={1.5}>
            <Stack direction={{ xs: "column", sm: "row" }} spacing={1.5}>
              <TextField select size="small" label="Subject type" value={subType} sx={{ minWidth: 140 }}
                onChange={(e) => setSubType(e.target.value as RecallSubjectType)}>
                <MenuItem value="LOT">LOT</MenuItem>
                <MenuItem value="SERIAL">SERIAL</MenuItem>
                <MenuItem value="PALLET">PALLET</MenuItem>
              </TextField>
              <TextField size="small" label="Subject UUID" fullWidth value={subId} onChange={(e) => setSubId(e.target.value)} />
              <Button variant="outlined" disabled={act.isPending || !subId.trim()} onClick={() => act.mutate("addSubject")}>
                Add subject
              </Button>
            </Stack>
            <Stack direction={{ xs: "column", sm: "row" }} spacing={1.5}>
              <TextField size="small" label="Reason / closure note" fullWidth value={note} onChange={(e) => setNote(e.target.value)} />
              <Button variant="outlined" disabled={act.isPending} onClick={() => act.mutate("trace")}>Run trace</Button>
              <Button variant="contained" color="warning" disabled={act.isPending} onClick={() => act.mutate("quarantine")}>
                Quarantine all
              </Button>
              <Button variant="contained" disabled={act.isPending} onClick={() => act.mutate("close")}>Close recall</Button>
            </Stack>
          </Stack>
        </Paper>
      )}

      <Paper sx={{ p: 2, mb: 2 }}>
        <Typography variant="h6" sx={{ mb: 1 }}>Subjects ({d.subjects.length})</Typography>
        <Stack direction="row" spacing={1} sx={{ flexWrap: "wrap" }}>
          {d.subjects.map((s) => <Chip key={s.id} label={`${s.subjectType}: ${s.subjectRef ?? s.subjectId}`} />)}
          {d.subjects.length === 0 && <Typography variant="body2" color="text.secondary">No subjects added.</Typography>}
        </Stack>
      </Paper>

      <Paper sx={{ p: 2, mb: 2 }}>
        <Typography variant="h6" sx={{ mb: 1 }}>Trace findings ({d.findings.length})</Typography>
        <Table size="small">
          <TableHead>
            <TableRow><TableCell>Location</TableCell><TableCell>Item</TableCell><TableCell>Lot</TableCell><TableCell>Qty</TableCell><TableCell>Status</TableCell><TableCell align="right">Update</TableCell></TableRow>
          </TableHead>
          <TableBody>
            {d.findings.map((f) => (
              <TableRow key={f.id}>
                <TableCell>{f.locationType} ({f.locationRef ?? f.locationId})</TableCell>
                <TableCell>{f.itemCode} – {f.itemName}</TableCell>
                <TableCell>{f.lotNo ?? "–"}</TableCell>
                <TableCell>{f.qty}</TableCell>
                <TableCell><Chip size="small" label={f.status} /></TableCell>
                <TableCell align="right">
                  {openEdit && (
                    <TextField select size="small" value={f.status}
                      onChange={(e) => updateFinding.mutate({ fid: f.id, status: e.target.value as RecallFindingStatus })}>
                      <MenuItem value="FOUND">FOUND</MenuItem>
                      <MenuItem value="QUARANTINED">QUARANTINED</MenuItem>
                      <MenuItem value="RETURNED">RETURNED</MenuItem>
                      <MenuItem value="REPLACED">REPLACED</MenuItem>
                      <MenuItem value="DISPOSED">DISPOSED</MenuItem>
                    </TextField>
                  )}
                </TableCell>
              </TableRow>
            ))}
            {d.findings.length === 0 && <TableRow><TableCell colSpan={6}>No findings yet — run trace.</TableCell></TableRow>}
          </TableBody>
        </Table>
      </Paper>

      <Paper sx={{ p: 2 }}>
        <Typography variant="h6" sx={{ mb: 1 }}>Audit log</Typography>
        {d.logs.map((l) => (
          <Typography key={l.id} variant="body2">
            {l.at.slice(0, 19).replace("T", " ")} · <strong>{l.event}</strong> — {l.note}
          </Typography>
        ))}
      </Paper>
    </Box>
  );
}
