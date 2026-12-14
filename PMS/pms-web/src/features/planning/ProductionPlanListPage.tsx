import { useState } from "react";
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
import { planningApi } from "./api";
import { planStatusColor, useProductionPlans } from "./hooks";
import { PLAN_LINE_SOURCES, PLAN_STATUSES, type PlanLineInput, type PlanLineSource, type PlanStatus } from "./types";

const errMsg = (e: unknown) =>
  (e as { response?: { data?: { message?: string } } } | null)?.response?.data?.message ?? "Operation failed";

const isoDateOffset = (days: number) => new Date(Date.now() + days * 86400000).toISOString().slice(0, 10);

interface DraftLine {
  itemId: string;
  plannedQty: string;
  uom: string;
  dueDate: string;
  priority: string;
  source: PlanLineSource;
  sourceRef: string;
}

export default function ProductionPlanListPage() {
  const canManage = useAuthStore((s) => s.hasPermission("PLAN_MANAGE"));
  const navigate = useNavigate();
  const qc = useQueryClient();

  const [factoryId, setFactoryId] = useState("");
  const [statusFilter, setStatusFilter] = useState<PlanStatus | "">("");
  const [error, setError] = useState<string | null>(null);

  const [createOpen, setCreateOpen] = useState(false);
  const [createFactoryId, setCreateFactoryId] = useState("");
  const [name, setName] = useState("");
  const [periodFrom, setPeriodFrom] = useState(() => isoDateOffset(0));
  const [periodTo, setPeriodTo] = useState(() => isoDateOffset(7));
  const [notes, setNotes] = useState("");
  const [lines, setLines] = useState<DraftLine[]>(() => [
    { itemId: "", plannedQty: "10", uom: "PCS", dueDate: isoDateOffset(7), priority: "5", source: "MANUAL", sourceRef: "" },
  ]);

  const factories = useQuery({ queryKey: ["factories"], queryFn: orgApi.factories });
  const items = useQuery({
    queryKey: ["mfg-items-for-plan"],
    queryFn: () => itemsApi.list({ status: "ACTIVE" }),
    enabled: createOpen,
  });
  const mfgItems = (items.data ?? []).filter((i) => i.kind === "FINISHED_GOOD" || i.kind === "SEMI_FINISHED");

  const list = useProductionPlans({
    factoryId: factoryId || undefined,
    status: statusFilter || undefined,
  });

  const factoryCode = (id: string) => factories.data?.find((f) => f.id === id)?.code ?? id.slice(0, 8);

  const create = useMutation({
    mutationFn: () => {
      const targetFactoryId = createFactoryId || factories.data?.[0]?.id || "";
      const payloadLines: PlanLineInput[] = lines
        .filter((l) => l.itemId)
        .map((l) => {
          const item = mfgItems.find((i) => i.id === l.itemId);
          return {
            itemId: l.itemId,
            plannedQty: Number(l.plannedQty) || 1,
            uom: (item?.baseUom ?? l.uom) || "PCS",
            dueDate: l.dueDate || periodTo,
            priority: Number(l.priority) || 5,
            source: l.source,
            sourceRef: l.sourceRef.trim() || undefined,
          };
        });
      return planningApi.createPlan({
        factoryId: targetFactoryId,
        name: name.trim(),
        periodFrom,
        periodTo,
        notes: notes.trim() || undefined,
        lines: payloadLines,
      });
    },
    onSuccess: (detail) => {
      setCreateOpen(false);
      setError(null);
      setName("");
      setNotes("");
      void qc.invalidateQueries({ queryKey: ["production-plans"] });
      navigate(`/planning/plans/${detail.id}`);
    },
    onError: (e) => setError(errMsg(e)),
  });

  const updateLine = (idx: number, patch: Partial<DraftLine>) =>
    setLines((prev) => prev.map((l, i) => (i === idx ? { ...l, ...patch } : l)));

  return (
    <Box>
      <Stack direction="row" sx={{ alignItems: "center", justifyContent: "space-between", mb: 2 }}>
        <Typography variant="h5">Production plans</Typography>
        <Stack direction="row" spacing={1}>
          <Button component={RouterLink} to="/planning/schedule" variant="outlined">Schedule & load</Button>
          {canManage && <Button variant="contained" onClick={() => setCreateOpen(true)}>New production plan</Button>}
        </Stack>
      </Stack>

      {error && <Alert severity="error" sx={{ mb: 2 }}>{error}</Alert>}

      <Stack direction="row" spacing={2} sx={{ mb: 2, flexWrap: "wrap" }}>
        <TextField select size="small" label="Factory" value={factoryId} sx={{ minWidth: 200 }} onChange={(e) => setFactoryId(e.target.value)}>
          <MenuItem value="">All factories</MenuItem>
          {(factories.data ?? []).map((f) => <MenuItem key={f.id} value={f.id}>{f.code} – {f.name}</MenuItem>)}
        </TextField>
        <TextField select size="small" label="Status" value={statusFilter} sx={{ minWidth: 160 }} onChange={(e) => setStatusFilter(e.target.value as PlanStatus | "")}>
          <MenuItem value="">All statuses</MenuItem>
          {PLAN_STATUSES.map((s) => <MenuItem key={s} value={s}>{s}</MenuItem>)}
        </TextField>
      </Stack>

      <TableContainer component={Paper}>
        <Table size="small">
          <TableHead>
            <TableRow>
              <TableCell>Number</TableCell>
              <TableCell>Plan name</TableCell>
              <TableCell>Factory</TableCell>
              <TableCell>Period</TableCell>
              <TableCell align="right">Lines</TableCell>
              <TableCell>Status</TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {(list.data ?? []).map((p) => (
              <TableRow key={p.id} hover>
                <TableCell><Link component={RouterLink} to={`/planning/plans/${p.id}`}>{p.no}</Link></TableCell>
                <TableCell>{p.name}</TableCell>
                <TableCell>{factoryCode(p.factoryId)}</TableCell>
                <TableCell>{p.periodFrom} – {p.periodTo}</TableCell>
                <TableCell align="right">{p.lineCount}</TableCell>
                <TableCell><Chip size="small" color={planStatusColor(p.status)} label={p.status} /></TableCell>
              </TableRow>
            ))}
            {list.data?.length === 0 && (
              <TableRow><TableCell colSpan={6}>No production plans found.</TableCell></TableRow>
            )}
          </TableBody>
        </Table>
      </TableContainer>

      <Dialog open={createOpen} onClose={() => setCreateOpen(false)} maxWidth="md" fullWidth>
        <DialogTitle>New production plan</DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ mt: 1 }}>
            <Stack direction={{ xs: "column", sm: "row" }} spacing={2}>
              <TextField
                select
                size="small"
                label="Factory"
                value={createFactoryId || factories.data?.[0]?.id || ""}
                onChange={(e) => setCreateFactoryId(e.target.value)}
                sx={{ minWidth: 200 }}
              >
                {(factories.data ?? []).map((f) => <MenuItem key={f.id} value={f.id}>{f.code} – {f.name}</MenuItem>)}
              </TextField>
              <TextField size="small" label="Plan name" value={name} onChange={(e) => setName(e.target.value)} fullWidth />
            </Stack>
            <Stack direction={{ xs: "column", sm: "row" }} spacing={2}>
              <TextField
                size="small"
                type="date"
                label="Period from"
                value={periodFrom}
                onChange={(e) => setPeriodFrom(e.target.value)}
                slotProps={{ inputLabel: { shrink: true } }}
              />
              <TextField
                size="small"
                type="date"
                label="Period to"
                value={periodTo}
                onChange={(e) => setPeriodTo(e.target.value)}
                slotProps={{ inputLabel: { shrink: true } }}
              />
              <TextField size="small" label="Notes" value={notes} onChange={(e) => setNotes(e.target.value)} fullWidth />
            </Stack>

            <Typography variant="subtitle2">Plan lines</Typography>
            {lines.map((line, idx) => (
              <Stack key={idx} direction={{ xs: "column", md: "row" }} spacing={1} sx={{ alignItems: "center" }}>
                <TextField
                  select
                  size="small"
                  label="Item"
                  value={line.itemId}
                  onChange={(e) => {
                    const chosen = mfgItems.find((i) => i.id === e.target.value);
                    updateLine(idx, { itemId: e.target.value, uom: chosen?.baseUom ?? line.uom });
                  }}
                  sx={{ minWidth: 200 }}
                >
                  {mfgItems.map((i) => <MenuItem key={i.id} value={i.id}>{i.code} – {i.name}</MenuItem>)}
                </TextField>
                <TextField
                  size="small"
                  type="number"
                  label="Qty"
                  value={line.plannedQty}
                  onChange={(e) => updateLine(idx, { plannedQty: e.target.value })}
                  sx={{ width: 95 }}
                />
                <TextField
                  size="small"
                  type="date"
                  label="Due date"
                  value={line.dueDate}
                  onChange={(e) => updateLine(idx, { dueDate: e.target.value })}
                  slotProps={{ inputLabel: { shrink: true } }}
                />
                <TextField
                  size="small"
                  type="number"
                  label="Priority"
                  value={line.priority}
                  onChange={(e) => updateLine(idx, { priority: e.target.value })}
                  sx={{ width: 80 }}
                />
                <TextField
                  select
                  size="small"
                  label="Source"
                  value={line.source}
                  onChange={(e) => updateLine(idx, { source: e.target.value as PlanLineSource })}
                  sx={{ minWidth: 115 }}
                >
                  {PLAN_LINE_SOURCES.map((s) => <MenuItem key={s} value={s}>{s}</MenuItem>)}
                </TextField>
                <TextField
                  size="small"
                  label="Ref"
                  value={line.sourceRef}
                  onChange={(e) => updateLine(idx, { sourceRef: e.target.value })}
                  sx={{ width: 120 }}
                />
              </Stack>
            ))}
            <Box>
              <Button
                size="small"
                onClick={() => setLines((prev) => [
                  ...prev,
                  { itemId: "", plannedQty: "10", uom: "PCS", dueDate: periodTo, priority: "5", source: "MANUAL", sourceRef: "" },
                ])}
              >
                Add line
              </Button>
            </Box>
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setCreateOpen(false)}>Cancel</Button>
          <Button
            variant="contained"
            disabled={create.isPending || !name.trim() || lines.every((l) => !l.itemId)}
            onClick={() => create.mutate()}
          >
            Create plan
          </Button>
        </DialogActions>
      </Dialog>
    </Box>
  );
}
