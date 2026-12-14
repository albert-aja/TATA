import { useState } from "react";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { Link as RouterLink, useParams } from "react-router-dom";
import {
  Alert, Box, Button, Chip, Dialog, DialogActions, DialogContent, DialogTitle,
  Link, Paper, Stack, Table, TableBody, TableCell, TableContainer, TableHead,
  TableRow, TextField, Typography,
} from "@mui/material";
import { useAuthStore } from "../../store/authStore";
import { planningApi } from "./api";
import { planStatusColor, usePlanReadiness, useProductionPlan } from "./hooks";

const errMsg = (e: unknown) =>
  (e as { response?: { data?: { message?: string } } } | null)?.response?.data?.message ?? "Operation failed";

export default function ProductionPlanDetailPage() {
  const { id } = useParams<{ id: string }>();
  const qc = useQueryClient();
  const canManage = useAuthStore((s) => s.hasPermission("PLAN_MANAGE"));
  const canWoManage = useAuthStore((s) => s.hasPermission("WO_MANAGE"));

  const planQuery = useProductionPlan(id);
  const readinessQuery = usePlanReadiness(id);

  const [error, setError] = useState<string | null>(null);
  const [info, setInfo] = useState<string | null>(null);
  const [cancelOpen, setCancelOpen] = useState(false);
  const [cancelReason, setCancelReason] = useState("");

  const refresh = () => {
    void qc.invalidateQueries({ queryKey: ["production-plan", id] });
    void qc.invalidateQueries({ queryKey: ["production-plan-readiness", id] });
    void qc.invalidateQueries({ queryKey: ["production-plans"] });
  };

  const confirm = useMutation({
    mutationFn: () => planningApi.confirmPlan(id!),
    onSuccess: () => {
      setError(null);
      setInfo("Production plan confirmed.");
      refresh();
    },
    onError: (e) => setError(errMsg(e)),
  });

  const generateAll = useMutation({
    mutationFn: (lineIds?: string[]) => planningApi.generateWorkOrders(id!, lineIds ? { lineIds } : {}),
    onSuccess: (res) => {
      setError(null);
      setInfo(`Generated ${res.createdWorkOrders.length} work order(s).`);
      refresh();
    },
    onError: (e) => setError(errMsg(e)),
  });

  const closePlan = useMutation({
    mutationFn: () => planningApi.closePlan(id!),
    onSuccess: () => {
      setError(null);
      setInfo("Production plan closed.");
      refresh();
    },
    onError: (e) => setError(errMsg(e)),
  });

  const cancelPlan = useMutation({
    mutationFn: () => planningApi.cancelPlan(id!, cancelReason.trim()),
    onSuccess: () => {
      setCancelOpen(false);
      setCancelReason("");
      setError(null);
      setInfo("Production plan cancelled.");
      refresh();
    },
    onError: (e) => setError(errMsg(e)),
  });

  const plan = planQuery.data;
  const readiness = readinessQuery.data;

  if (!plan) {
    return <Typography>Loading production plan…</Typography>;
  }

  return (
    <Box>
      <Stack direction="row" sx={{ alignItems: "center", justifyContent: "space-between", mb: 2, flexWrap: "wrap", gap: 1 }}>
        <Stack direction="row" spacing={1.5} sx={{ alignItems: "center" }}>
          <Typography variant="h5">{plan.no} — {plan.name}</Typography>
          <Chip size="small" color={planStatusColor(plan.status)} label={plan.status} />
        </Stack>
        <Stack direction="row" spacing={1} sx={{ flexWrap: "wrap" }}>
          <Button component={RouterLink} to="/planning/schedule" variant="outlined" size="small">View schedule</Button>
          {canManage && plan.status === "DRAFT" && (
            <Button variant="contained" onClick={() => confirm.mutate()} disabled={confirm.isPending}>Confirm</Button>
          )}
          {canManage && canWoManage && plan.status === "CONFIRMED" && (
            <Button variant="contained" onClick={() => generateAll.mutate(undefined)} disabled={generateAll.isPending}>
              Generate work orders
            </Button>
          )}
          {canManage && plan.status === "CONFIRMED" && (
            <Button variant="outlined" onClick={() => closePlan.mutate()} disabled={closePlan.isPending}>Close</Button>
          )}
          {canManage && (plan.status === "DRAFT" || plan.status === "CONFIRMED") && (
            <Button color="error" variant="outlined" onClick={() => setCancelOpen(true)}>Cancel plan</Button>
          )}
        </Stack>
      </Stack>

      {error && <Alert severity="error" sx={{ mb: 2 }}>{error}</Alert>}
      {info && <Alert severity="success" sx={{ mb: 2 }}>{info}</Alert>}

      <Paper sx={{ p: 2, mb: 3 }}>
        <Stack direction="row" spacing={4} sx={{ flexWrap: "wrap" }}>
          <Box>
            <Typography variant="caption" color="text.secondary">Planning period</Typography>
            <Typography>{plan.periodFrom} to {plan.periodTo}</Typography>
          </Box>
          <Box>
            <Typography variant="caption" color="text.secondary">Version</Typography>
            <Typography>v{plan.version}</Typography>
          </Box>
          {plan.notes && (
            <Box>
              <Typography variant="caption" color="text.secondary">Notes</Typography>
              <Typography>{plan.notes}</Typography>
            </Box>
          )}
          {plan.statusReason && (
            <Box>
              <Typography variant="caption" color="text.secondary">Cancel reason</Typography>
              <Typography>{plan.statusReason}</Typography>
            </Box>
          )}
        </Stack>
      </Paper>

      <Typography variant="h6" sx={{ mb: 1 }}>Plan lines & generated work orders</Typography>
      <TableContainer component={Paper} sx={{ mb: 3 }}>
        <Table size="small">
          <TableHead>
            <TableRow>
              <TableCell>#</TableCell>
              <TableCell>Item</TableCell>
              <TableCell align="right">Planned</TableCell>
              <TableCell align="right">FG available</TableCell>
              <TableCell align="right">Remaining (base)</TableCell>
              <TableCell>Due date</TableCell>
              <TableCell>Priority</TableCell>
              <TableCell>Source</TableCell>
              <TableCell>Work orders</TableCell>
              <TableCell>Action</TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {plan.lines.map((line) => (
              <TableRow key={line.id}>
                <TableCell>{line.lineNo}</TableCell>
                <TableCell>{line.itemCode} – {line.itemName}</TableCell>
                <TableCell align="right">{line.plannedQty} {line.uom}</TableCell>
                <TableCell align="right">{line.fgAvailableBaseQty} {line.baseUom}</TableCell>
                <TableCell align="right">{line.remainingBaseQty} {line.baseUom}</TableCell>
                <TableCell>{line.dueDate}</TableCell>
                <TableCell>{line.priority}</TableCell>
                <TableCell>{line.source}{line.sourceRef ? ` (${line.sourceRef})` : ""}</TableCell>
                <TableCell>
                  <Stack direction="row" spacing={0.5} sx={{ flexWrap: "wrap" }}>
                    {line.workOrders.map((wo) => (
                      <Link key={wo.id} component={RouterLink} to={`/work-orders/${wo.id}`} variant="body2">
                        {wo.no} ({wo.status})
                      </Link>
                    ))}
                    {line.workOrders.length === 0 && "–"}
                  </Stack>
                </TableCell>
                <TableCell>
                  {canManage && canWoManage && plan.status === "CONFIRMED" && line.remainingBaseQty > 0 && (
                    <Button size="small" onClick={() => generateAll.mutate([line.id])}>Generate WO</Button>
                  )}
                </TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      </TableContainer>

      <Stack direction="row" spacing={1.5} sx={{ alignItems: "center", mb: 1 }}>
        <Typography variant="h6">Material readiness (BOM demand vs. available stock)</Typography>
        {readiness && (
          <Chip
            size="small"
            color={readiness.ready ? "success" : "warning"}
            label={readiness.ready ? "Materials ready" : "Shortages / missing BOM"}
          />
        )}
      </Stack>

      {readiness && readiness.missingBomItemCodes.length > 0 && (
        <Alert severity="warning" sx={{ mb: 2 }}>
          No approved BOM found for: {readiness.missingBomItemCodes.join(", ")}
        </Alert>
      )}

      <TableContainer component={Paper}>
        <Table size="small">
          <TableHead>
            <TableRow>
              <TableCell>Component</TableCell>
              <TableCell align="right">Gross required</TableCell>
              <TableCell align="right">On hand</TableCell>
              <TableCell align="right">Reserved</TableCell>
              <TableCell align="right">Available</TableCell>
              <TableCell align="right">Shortage</TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {(readiness?.components ?? []).map((c) => (
              <TableRow key={c.componentItemId}>
                <TableCell>{c.componentCode} – {c.componentName}</TableCell>
                <TableCell align="right">{c.grossRequiredBaseQty} {c.baseUom}</TableCell>
                <TableCell align="right">{c.onHandBaseQty} {c.baseUom}</TableCell>
                <TableCell align="right">{c.reservedBaseQty} {c.baseUom}</TableCell>
                <TableCell align="right">{c.availableBaseQty} {c.baseUom}</TableCell>
                <TableCell align="right">
                  {c.shortageBaseQty > 0
                    ? <Chip size="small" color="error" label={`${c.shortageBaseQty} ${c.baseUom}`} />
                    : <Chip size="small" color="success" label="OK" />}
                </TableCell>
              </TableRow>
            ))}
            {readiness?.components.length === 0 && (
              <TableRow><TableCell colSpan={6}>No open BOM component demand for this plan.</TableCell></TableRow>
            )}
          </TableBody>
        </Table>
      </TableContainer>

      <Dialog open={cancelOpen} onClose={() => setCancelOpen(false)} maxWidth="sm" fullWidth>
        <DialogTitle>Cancel production plan</DialogTitle>
        <DialogContent>
          <TextField
            autoFocus
            fullWidth
            size="small"
            label="Cancellation reason"
            value={cancelReason}
            onChange={(e) => setCancelReason(e.target.value)}
            sx={{ mt: 1 }}
          />
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setCancelOpen(false)}>Back</Button>
          <Button
            color="error"
            variant="contained"
            disabled={!cancelReason.trim() || cancelPlan.isPending}
            onClick={() => cancelPlan.mutate()}
          >
            Confirm cancel
          </Button>
        </DialogActions>
      </Dialog>
    </Box>
  );
}
