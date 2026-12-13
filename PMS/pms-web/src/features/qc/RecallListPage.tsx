import { useRef, useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Link as RouterLink, useNavigate } from "react-router-dom";
import {
  Alert, Box, Button, Chip, Dialog, DialogActions, DialogContent, DialogTitle,
  Link, MenuItem, Paper, Stack, Table, TableBody, TableCell, TableContainer,
  TableHead, TableRow, TextField, Typography,
} from "@mui/material";
import { useAuthStore } from "../../store/authStore";
import { orgApi } from "../org/api";
import { qcApi } from "./api";
import { recallStatusColor, severityColor } from "./statusColor";
import type { QcSeverity, RecallStatus, RecallSubjectType } from "./types";

const errorMsg = (e: unknown) =>
  (e as { response?: { data?: { message?: string } } } | null)?.response?.data?.message ?? "Failed to open recall";

export default function RecallListPage() {
  const canManage = useAuthStore((s) => s.hasPermission("QC_RECALL_MANAGE"));
  const navigate = useNavigate();
  const qc = useQueryClient();

  const [status, setStatus] = useState<RecallStatus | "">("");
  const [openNew, setOpenNew] = useState(false);
  const [factoryId, setFactoryId] = useState("");
  const [severity, setSeverity] = useState<QcSeverity>("CRITICAL");
  const [reason, setReason] = useState("");
  const [subjectType, setSubjectType] = useState<RecallSubjectType>("LOT");
  const [subjectId, setSubjectId] = useState("");
  const [error, setError] = useState<string | null>(null);
  const createKey = useRef(crypto.randomUUID());

  const factories = useQuery({ queryKey: ["factories"], queryFn: orgApi.factories, enabled: openNew });
  const list = useQuery({
    queryKey: ["qc-recalls", status],
    queryFn: () => qcApi.recalls({ status: status || undefined }),
  });

  const create = useMutation({
    mutationFn: () =>
      qcApi.createRecall({
        factoryId: factoryId || null,
        severity,
        reason: reason.trim(),
        runTrace: Boolean(subjectId.trim()),
        subjects: subjectId.trim() ? [{ subjectType, subjectId: subjectId.trim() }] : [],
      }, createKey.current),
    onSuccess: (res) => {
      createKey.current = crypto.randomUUID();
      setOpenNew(false);
      setError(null);
      void qc.invalidateQueries({ queryKey: ["qc-recalls"] });
      void navigate(`/quality/recalls/${res.id}`);
    },
    onError: (e) => setError(errorMsg(e)),
  });

  return (
    <Box>
      <Stack direction="row" sx={{ alignItems: "center", justifyContent: "space-between", mb: 2 }}>
        <Typography variant="h5">Recalls</Typography>
        {canManage && <Button variant="contained" color="error" onClick={() => setOpenNew(true)}>Open recall</Button>}
      </Stack>

      <Stack direction="row" spacing={2} sx={{ mb: 2 }}>
        <TextField select size="small" label="Status" value={status} sx={{ minWidth: 180 }}
          onChange={(e) => setStatus(e.target.value as RecallStatus | "")}>
          <MenuItem value="">All statuses</MenuItem>
          <MenuItem value="OPEN">Open</MenuItem>
          <MenuItem value="ACTION_IN_PROGRESS">Action in progress</MenuItem>
          <MenuItem value="CLOSED">Closed</MenuItem>
        </TextField>
      </Stack>

      <TableContainer component={Paper}>
        <Table size="small">
          <TableHead>
            <TableRow>
              <TableCell>Number</TableCell><TableCell>Reason</TableCell><TableCell>Severity</TableCell>
              <TableCell>Subjects</TableCell><TableCell>Findings</TableCell><TableCell>Opened</TableCell><TableCell>Status</TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {(list.data ?? []).map((r) => (
              <TableRow key={r.id} hover>
                <TableCell><Link component={RouterLink} to={`/quality/recalls/${r.id}`}>{r.no}</Link></TableCell>
                <TableCell>{r.reason}</TableCell>
                <TableCell><Chip size="small" color={severityColor(r.severity)} label={r.severity} /></TableCell>
                <TableCell>{r.subjectCount}</TableCell>
                <TableCell>{r.findingCount}</TableCell>
                <TableCell>{r.openedAt.slice(0, 10)}</TableCell>
                <TableCell><Chip size="small" color={recallStatusColor(r.status)} label={r.status} /></TableCell>
              </TableRow>
            ))}
            {list.data?.length === 0 && <TableRow><TableCell colSpan={7}>No recalls found.</TableCell></TableRow>}
          </TableBody>
        </Table>
      </TableContainer>

      <Dialog open={openNew} onClose={() => setOpenNew(false)} maxWidth="sm" fullWidth>
        <DialogTitle>Open recall</DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ mt: 1 }}>
            {error && <Alert severity="error">{error}</Alert>}
            <TextField select label="Factory (blank = org-wide)" size="small" value={factoryId} onChange={(e) => setFactoryId(e.target.value)}>
              <MenuItem value="">Organization-wide</MenuItem>
              {(factories.data ?? []).map((f) => <MenuItem key={f.id} value={f.id}>{f.code} – {f.name}</MenuItem>)}
            </TextField>
            <TextField select label="Severity" size="small" value={severity} onChange={(e) => setSeverity(e.target.value as QcSeverity)}>
              <MenuItem value="MINOR">MINOR</MenuItem>
              <MenuItem value="MAJOR">MAJOR</MenuItem>
              <MenuItem value="CRITICAL">CRITICAL</MenuItem>
            </TextField>
            <TextField label="Reason" size="small" value={reason} onChange={(e) => setReason(e.target.value)} required />
            <Stack direction="row" spacing={2}>
              <TextField select label="Initial subject type" size="small" value={subjectType} sx={{ minWidth: 160 }}
                onChange={(e) => setSubjectType(e.target.value as RecallSubjectType)}>
                <MenuItem value="LOT">LOT</MenuItem>
                <MenuItem value="SERIAL">SERIAL</MenuItem>
                <MenuItem value="PALLET">PALLET</MenuItem>
              </TextField>
              <TextField label="Subject ID (UUID, optional)" size="small" fullWidth value={subjectId}
                onChange={(e) => setSubjectId(e.target.value)} />
            </Stack>
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setOpenNew(false)}>Cancel</Button>
          <Button variant="contained" color="error" disabled={create.isPending || !reason.trim()} onClick={() => create.mutate()}>
            Open recall
          </Button>
        </DialogActions>
      </Dialog>
    </Box>
  );
}
