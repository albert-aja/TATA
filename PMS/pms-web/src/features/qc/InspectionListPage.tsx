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
import { inspectionStatusColor } from "./statusColor";
import type { QcInspectionStatus, QcPlanType, QcSubjectType } from "./types";

const errorMsg = (e: unknown) =>
  (e as { response?: { data?: { message?: string } } } | null)?.response?.data?.message ?? "Failed to create inspection";

export default function InspectionListPage() {
  const canInspect = useAuthStore((s) => s.hasPermission("QC_INSPECT"));
  const navigate = useNavigate();
  const qc = useQueryClient();

  const [factoryId, setFactoryId] = useState("");
  const [type, setType] = useState<QcPlanType | "">("");
  const [status, setStatus] = useState<QcInspectionStatus | "">("");
  const [openNew, setOpenNew] = useState(false);

  // Create form state
  const [newFactoryId, setNewFactoryId] = useState("");
  const [newType, setNewType] = useState<QcPlanType>("IN_PROCESS");
  const [newSubjectType, setNewSubjectType] = useState<QcSubjectType>("WO_OPERATION");
  const [newSubjectId, setNewSubjectId] = useState("");
  const [newItemId, setNewItemId] = useState("");
  const [newSampleQty, setNewSampleQty] = useState("1");
  const [error, setError] = useState<string | null>(null);
  const createKey = useRef(crypto.randomUUID());

  const factories = useQuery({ queryKey: ["factories"], queryFn: orgApi.factories });
  const items = useQuery({ queryKey: ["items-for-qc-insp"], queryFn: () => itemsApi.list({ status: "ACTIVE" }), enabled: openNew });
  const list = useQuery({
    queryKey: ["qc-inspections", factoryId, type, status],
    queryFn: () => qcApi.inspections({ factoryId: factoryId || undefined, type: type || undefined, status: status || undefined }),
  });

  const create = useMutation({
    mutationFn: () =>
      qcApi.createInspection({
        factoryId: newFactoryId || factories.data?.[0]?.id || "",
        inspectionType: newType,
        subjectType: newSubjectType,
        subjectId: newSubjectId.trim() || crypto.randomUUID(),
        itemId: newItemId,
        sampleQty: Number(newSampleQty) > 0 ? Number(newSampleQty) : undefined,
      }, createKey.current),
    onSuccess: (res) => {
      createKey.current = crypto.randomUUID();
      setOpenNew(false);
      setError(null);
      void qc.invalidateQueries({ queryKey: ["qc-inspections"] });
      void navigate(`/quality/inspections/${res.id}`);
    },
    onError: (e) => setError(errorMsg(e)),
  });

  return (
    <Box>
      <Stack direction="row" sx={{ alignItems: "center", justifyContent: "space-between", mb: 2 }}>
        <Typography variant="h5">QC inspections</Typography>
        {canInspect && <Button variant="contained" onClick={() => setOpenNew(true)}>New inspection</Button>}
      </Stack>

      <Stack direction={{ xs: "column", md: "row" }} spacing={2} sx={{ mb: 2 }}>
        <TextField select size="small" label="Factory" value={factoryId} sx={{ minWidth: 200 }} onChange={(e) => setFactoryId(e.target.value)}>
          <MenuItem value="">All factories</MenuItem>
          {(factories.data ?? []).map((f) => <MenuItem key={f.id} value={f.id}>{f.code} – {f.name}</MenuItem>)}
        </TextField>
        <TextField select size="small" label="Type" value={type} sx={{ minWidth: 160 }} onChange={(e) => setType(e.target.value as QcPlanType | "")}>
          <MenuItem value="">All types</MenuItem>
          <MenuItem value="INCOMING">Incoming</MenuItem>
          <MenuItem value="IN_PROCESS">In-process</MenuItem>
          <MenuItem value="FINAL">Final</MenuItem>
        </TextField>
        <TextField select size="small" label="Status" value={status} sx={{ minWidth: 160 }} onChange={(e) => setStatus(e.target.value as QcInspectionStatus | "")}>
          <MenuItem value="">All statuses</MenuItem>
          <MenuItem value="OPEN">Open</MenuItem>
          <MenuItem value="PASSED">Passed</MenuItem>
          <MenuItem value="FAILED">Failed</MenuItem>
          <MenuItem value="CONDITIONAL">Conditional</MenuItem>
        </TextField>
      </Stack>

      <TableContainer component={Paper}>
        <Table size="small">
          <TableHead>
            <TableRow>
              <TableCell>Number</TableCell><TableCell>Type</TableCell><TableCell>Item</TableCell>
              <TableCell>Lot</TableCell><TableCell>Plan</TableCell><TableCell>Started</TableCell><TableCell>Status</TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {(list.data ?? []).map((i) => (
              <TableRow key={i.id} hover>
                <TableCell><Link component={RouterLink} to={`/quality/inspections/${i.id}`}>{i.no}</Link></TableCell>
                <TableCell>{i.inspectionType}</TableCell>
                <TableCell>{i.itemCode} – {i.itemName}</TableCell>
                <TableCell>{i.lotNo ?? "–"}</TableCell>
                <TableCell>{i.planCode} v{i.planVersion}</TableCell>
                <TableCell>{i.startedAt.slice(0, 10)}</TableCell>
                <TableCell><Chip size="small" color={inspectionStatusColor(i.status)} label={i.status} /></TableCell>
              </TableRow>
            ))}
            {list.data?.length === 0 && <TableRow><TableCell colSpan={7}>No QC inspections found.</TableCell></TableRow>}
          </TableBody>
        </Table>
      </TableContainer>

      <Dialog open={openNew} onClose={() => setOpenNew(false)} maxWidth="sm" fullWidth>
        <DialogTitle>New QC inspection</DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ mt: 1 }}>
            {error && <Alert severity="error">{error}</Alert>}
            <TextField select label="Factory" size="small" value={newFactoryId || factories.data?.[0]?.id || ""}
              onChange={(e) => setNewFactoryId(e.target.value)}>
              {(factories.data ?? []).map((f) => <MenuItem key={f.id} value={f.id}>{f.code} – {f.name}</MenuItem>)}
            </TextField>
            <Stack direction="row" spacing={2}>
              <TextField select label="Inspection type" size="small" value={newType} fullWidth
                onChange={(e) => setNewType(e.target.value as QcPlanType)}>
                <MenuItem value="INCOMING">INCOMING</MenuItem>
                <MenuItem value="IN_PROCESS">IN_PROCESS</MenuItem>
                <MenuItem value="FINAL">FINAL</MenuItem>
              </TextField>
              <TextField select label="Subject type" size="small" value={newSubjectType} fullWidth
                onChange={(e) => setNewSubjectType(e.target.value as QcSubjectType)}>
                <MenuItem value="RECEIPT_LINE">RECEIPT_LINE</MenuItem>
                <MenuItem value="WO_OPERATION">WO_OPERATION</MenuItem>
                <MenuItem value="WO_OUTPUT">WO_OUTPUT</MenuItem>
                <MenuItem value="PALLET">PALLET</MenuItem>
                <MenuItem value="LOT">LOT</MenuItem>
              </TextField>
            </Stack>
            <TextField select label="Item" size="small" value={newItemId} onChange={(e) => setNewItemId(e.target.value)} required>
              {(items.data ?? []).map((i) => <MenuItem key={i.id} value={i.id}>{i.code} – {i.name}</MenuItem>)}
            </TextField>
            <TextField label="Subject ID (UUID, optional)" size="small" value={newSubjectId} onChange={(e) => setNewSubjectId(e.target.value)} />
            <TextField label="Sample quantity" type="number" size="small" value={newSampleQty} onChange={(e) => setNewSampleQty(e.target.value)} />
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setOpenNew(false)}>Cancel</Button>
          <Button variant="contained" disabled={create.isPending || !newItemId} onClick={() => create.mutate()}>Start inspection</Button>
        </DialogActions>
      </Dialog>
    </Box>
  );
}
