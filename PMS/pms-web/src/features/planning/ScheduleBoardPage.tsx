import { useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Link as RouterLink } from "react-router-dom";
import {
  Alert, Box, Button, Chip, Dialog, DialogActions, DialogContent, DialogTitle,
  Link, MenuItem, Paper, Stack, Table, TableBody, TableCell, TableContainer,
  TableHead, TableRow, TextField, Typography,
} from "@mui/material";
import { useAuthStore } from "../../store/authStore";
import { orgApi } from "../org/api";
import { shiftsApi } from "../shifts/api";
import { planningApi } from "./api";
import { useScheduleView } from "./hooks";
import type { ScheduledWorkOrderItem } from "./types";

const errMsg = (e: unknown) =>
  (e as { response?: { data?: { message?: string } } } | null)?.response?.data?.message ?? "Operation failed";

const isoDateOffset = (days: number) => new Date(Date.now() + days * 86400000).toISOString().slice(0, 10);

export default function ScheduleBoardPage() {
  const canReschedule = useAuthStore((s) => s.hasPermission("PLAN_MANAGE") || s.hasPermission("WO_MANAGE"));
  const qc = useQueryClient();

  const [factoryId, setFactoryId] = useState("");
  const [from, setFrom] = useState(() => isoDateOffset(0));
  const [to, setTo] = useState(() => isoDateOffset(14));
  const [workstationId, setWorkstationId] = useState("");
  const [error, setError] = useState<string | null>(null);

  const [editingWo, setEditingWo] = useState<ScheduledWorkOrderItem | null>(null);
  const [editStart, setEditStart] = useState("");
  const [editEnd, setEditEnd] = useState("");
  const [editPriority, setEditPriority] = useState("5");

  const factories = useQuery({ queryKey: ["factories"], queryFn: orgApi.factories });
  const effectiveFactoryId = factoryId || factories.data?.[0]?.id || "";

  const workstations = useQuery({
    queryKey: ["planning-workstations", effectiveFactoryId],
    queryFn: () => shiftsApi.workstations({ factoryId: effectiveFactoryId, active: true }),
    enabled: !!effectiveFactoryId,
  });

  const schedule = useScheduleView({
    factoryId: effectiveFactoryId,
    from: from || undefined,
    to: to || undefined,
    workstationId: workstationId || undefined,
  });

  const reschedule = useMutation({
    mutationFn: () => planningApi.rescheduleWorkOrder(editingWo!.id, {
      plannedStart: editStart || null,
      plannedEnd: editEnd || null,
      priority: Number(editPriority) || editingWo!.priority,
      version: editingWo!.version,
    }),
    onSuccess: () => {
      setEditingWo(null);
      setError(null);
      void qc.invalidateQueries({ queryKey: ["planning-schedule"] });
    },
    onError: (e) => setError(errMsg(e)),
  });

  const openReschedule = (wo: ScheduledWorkOrderItem) => {
    setEditingWo(wo);
    setEditStart(wo.plannedStart ?? "");
    setEditEnd(wo.plannedEnd ?? "");
    setEditPriority(String(wo.priority));
  };

  return (
    <Box>
      <Stack direction="row" sx={{ alignItems: "center", justifyContent: "space-between", mb: 2 }}>
        <Typography variant="h5">Production schedule & workstation load</Typography>
        <Button component={RouterLink} to="/planning/plans" variant="outlined">Production plans</Button>
      </Stack>

      {error && <Alert severity="error" sx={{ mb: 2 }}>{error}</Alert>}

      <Stack direction="row" spacing={2} sx={{ mb: 3, flexWrap: "wrap" }}>
        <TextField
          select
          size="small"
          label="Factory"
          value={effectiveFactoryId}
          sx={{ minWidth: 200 }}
          onChange={(e) => {
            setFactoryId(e.target.value);
            setWorkstationId("");
          }}
        >
          {(factories.data ?? []).map((f) => <MenuItem key={f.id} value={f.id}>{f.code} – {f.name}</MenuItem>)}
        </TextField>
        <TextField
          size="small"
          type="date"
          label="From"
          value={from}
          onChange={(e) => setFrom(e.target.value)}
          slotProps={{ inputLabel: { shrink: true } }}
        />
        <TextField
          size="small"
          type="date"
          label="To"
          value={to}
          onChange={(e) => setTo(e.target.value)}
          slotProps={{ inputLabel: { shrink: true } }}
        />
        <TextField
          select
          size="small"
          label="Workstation"
          value={workstationId}
          sx={{ minWidth: 200 }}
          onChange={(e) => setWorkstationId(e.target.value)}
        >
          <MenuItem value="">All workstations</MenuItem>
          {(workstations.data ?? []).map((w) => <MenuItem key={w.id} value={w.id}>{w.code} – {w.name}</MenuItem>)}
        </TextField>
      </Stack>

      <Typography variant="h6" sx={{ mb: 1 }}>Workstation capacity & load</Typography>
      <TableContainer component={Paper} sx={{ mb: 3 }}>
        <Table size="small">
          <TableHead>
            <TableRow>
              <TableCell>Workstation</TableCell>
              <TableCell>Type</TableCell>
              <TableCell align="right">Operations</TableCell>
              <TableCell align="right">Scheduled (min)</TableCell>
              <TableCell align="right">Shift capacity (min)</TableCell>
              <TableCell align="right">Utilization</TableCell>
              <TableCell>Status</TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {(schedule.data?.workstationLoads ?? []).map((ws) => (
              <TableRow key={ws.workstationId}>
                <TableCell>{ws.workstationCode} – {ws.workstationName}</TableCell>
                <TableCell>{ws.workstationType}</TableCell>
                <TableCell align="right">{ws.operationCount}</TableCell>
                <TableCell align="right">{ws.scheduledMinutes}</TableCell>
                <TableCell align="right">{ws.availableShiftMinutes}</TableCell>
                <TableCell align="right">{ws.utilizationPct != null ? `${ws.utilizationPct}%` : "–"}</TableCell>
                <TableCell>
                  {ws.availableShiftMinutes === 0 && (
                    <Chip size="small" color="default" label="No shift schedule" />
                  )}
                  {ws.availableShiftMinutes > 0 && ws.overloaded && (
                    <Chip size="small" color="error" label="Overloaded" />
                  )}
                  {ws.availableShiftMinutes > 0 && !ws.overloaded && (
                    <Chip size="small" color="success" label="OK" />
                  )}
                </TableCell>
              </TableRow>
            ))}
            {schedule.data?.workstationLoads.length === 0 && (
              <TableRow><TableCell colSpan={7}>No active workstations found.</TableCell></TableRow>
            )}
          </TableBody>
        </Table>
      </TableContainer>

      <Typography variant="h6" sx={{ mb: 1 }}>Scheduled work orders</Typography>
      <TableContainer component={Paper}>
        <Table size="small">
          <TableHead>
            <TableRow>
              <TableCell>WO</TableCell>
              <TableCell>Item</TableCell>
              <TableCell align="right">Qty</TableCell>
              <TableCell>Planned window</TableCell>
              <TableCell align="right">Priority</TableCell>
              <TableCell align="right">Est. minutes</TableCell>
              <TableCell>Status</TableCell>
              <TableCell>Action</TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {(schedule.data?.workOrders ?? []).map((wo) => (
              <TableRow key={wo.id}>
                <TableCell><Link component={RouterLink} to={`/work-orders/${wo.id}`}>{wo.no}</Link></TableCell>
                <TableCell>{wo.itemCode} – {wo.itemName}</TableCell>
                <TableCell align="right">{wo.plannedQty} {wo.uom}</TableCell>
                <TableCell>{wo.plannedStart ?? "Unscheduled"} → {wo.plannedEnd ?? "–"}</TableCell>
                <TableCell align="right">{wo.priority}</TableCell>
                <TableCell align="right">{wo.totalPlannedMinutes}</TableCell>
                <TableCell><Chip size="small" label={wo.status} /></TableCell>
                <TableCell>
                  {canReschedule && (
                    <Button size="small" onClick={() => openReschedule(wo)}>Reschedule</Button>
                  )}
                </TableCell>
              </TableRow>
            ))}
            {schedule.data?.workOrders.length === 0 && (
              <TableRow><TableCell colSpan={8}>No work orders in this horizon.</TableCell></TableRow>
            )}
          </TableBody>
        </Table>
      </TableContainer>

      <Dialog open={!!editingWo} onClose={() => setEditingWo(null)} maxWidth="xs" fullWidth>
        <DialogTitle>Reschedule {editingWo?.no}</DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ mt: 1 }}>
            <TextField
              size="small"
              type="date"
              label="Planned start"
              value={editStart}
              onChange={(e) => setEditStart(e.target.value)}
              slotProps={{ inputLabel: { shrink: true } }}
            />
            <TextField
              size="small"
              type="date"
              label="Planned end"
              value={editEnd}
              onChange={(e) => setEditEnd(e.target.value)}
              slotProps={{ inputLabel: { shrink: true } }}
            />
            <TextField
              size="small"
              type="number"
              label="Priority (1-9)"
              value={editPriority}
              onChange={(e) => setEditPriority(e.target.value)}
            />
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setEditingWo(null)}>Cancel</Button>
          <Button variant="contained" disabled={reschedule.isPending} onClick={() => reschedule.mutate()}>
            Save schedule
          </Button>
        </DialogActions>
      </Dialog>
    </Box>
  );
}
