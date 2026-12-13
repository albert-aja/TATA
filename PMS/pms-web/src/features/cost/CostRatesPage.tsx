import { useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import {
  Alert, Box, Button, Chip, Dialog, DialogActions, DialogContent, DialogTitle,
  MenuItem, Paper, Stack, Table, TableBody, TableCell, TableContainer, TableHead,
  TableRow, TextField, Typography,
} from "@mui/material";
import { useAuthStore } from "../../store/authStore";
import { orgApi } from "../org/api";
import { shiftsApi } from "../shifts/api";
import { costApi } from "./api";
import { costStatusColor, useCostRates } from "./hooks";
import type { CostLifecycleStatus, CostRate, CostRateType } from "./types";

const errMsg = (e: unknown) =>
  (e as { response?: { data?: { message?: string } } } | null)?.response?.data?.message ?? "Operation failed";

export default function CostRatesPage() {
  const canManage = useAuthStore((s) => s.hasPermission("COST_RATE_MANAGE"));
  const canApprove = useAuthStore((s) => s.hasPermission("COST_STD_APPROVE"));
  const qc = useQueryClient();

  const [factoryId, setFactoryId] = useState("");
  const [rateType, setRateType] = useState<CostRateType | "">("");
  const [statusFilter, setStatusFilter] = useState<CostLifecycleStatus | "">("");
  const [error, setError] = useState<string | null>(null);

  const [dialogOpen, setDialogOpen] = useState(false);
  const [editing, setEditing] = useState<CostRate | null>(null);
  const [formFactoryId, setFormFactoryId] = useState("");
  const [formType, setFormType] = useState<CostRateType>("LABOR");
  const [formWorkstationId, setFormWorkstationId] = useState("");
  const [formRate, setFormRate] = useState("");
  const [formEffectiveFrom, setFormEffectiveFrom] = useState(new Date().toISOString().slice(0, 10));

  const [rejectTarget, setRejectTarget] = useState<CostRate | null>(null);
  const [rejectReason, setRejectReason] = useState("");

  const factories = useQuery({ queryKey: ["factories"], queryFn: orgApi.factories });
  const targetFactory = formFactoryId || factories.data?.[0]?.id || "";
  const workstations = useQuery({
    queryKey: ["workstations", targetFactory],
    queryFn: () => shiftsApi.workstations({ factoryId: targetFactory, active: true }),
    enabled: dialogOpen && !editing && !!targetFactory,
  });

  const rates = useCostRates({
    factoryId: factoryId || undefined,
    rateType: rateType || undefined,
    status: statusFilter || undefined,
  });

  const invalidate = () => void qc.invalidateQueries({ queryKey: ["cost-rates"] });

  const save = useMutation({
    mutationFn: () => {
      const rateNum = Number(formRate);
      if (editing) {
        return costApi.updateRate(editing.id, {
          ratePerHour: rateNum,
          currency: "IDR",
          effectiveFrom: formEffectiveFrom,
        });
      }
      return costApi.createRate({
        factoryId: targetFactory,
        rateType: formType,
        workstationId: formWorkstationId || null,
        ratePerHour: rateNum,
        currency: "IDR",
        effectiveFrom: formEffectiveFrom,
      });
    },
    onSuccess: () => {
      setDialogOpen(false);
      setEditing(null);
      setError(null);
      invalidate();
    },
    onError: (e) => setError(errMsg(e)),
  });

  const submit = useMutation({
    mutationFn: (id: string) => costApi.submitRate(id),
    onSuccess: () => { setError(null); invalidate(); },
    onError: (e) => setError(errMsg(e)),
  });

  const approve = useMutation({
    mutationFn: (id: string) => costApi.approveRate(id),
    onSuccess: () => { setError(null); invalidate(); },
    onError: (e) => setError(errMsg(e)),
  });

  const reject = useMutation({
    mutationFn: ({ id, reason }: { id: string; reason: string }) => costApi.rejectRate(id, reason),
    onSuccess: () => { setRejectTarget(null); setRejectReason(""); setError(null); invalidate(); },
    onError: (e) => setError(errMsg(e)),
  });

  const factoryName = (fid: string) => factories.data?.find((f) => f.id === fid)?.name ?? fid;

  const openCreate = () => {
    setEditing(null);
    setFormFactoryId(factoryId || factories.data?.[0]?.id || "");
    setFormType("LABOR");
    setFormWorkstationId("");
    setFormRate("");
    setFormEffectiveFrom(new Date().toISOString().slice(0, 10));
    setDialogOpen(true);
  };

  const openEdit = (r: CostRate) => {
    setEditing(r);
    setFormFactoryId(r.factoryId);
    setFormType(r.rateType);
    setFormWorkstationId(r.workstationId ?? "");
    setFormRate(String(r.ratePerHour));
    setFormEffectiveFrom(r.effectiveFrom);
    setDialogOpen(true);
  };

  return (
    <Box>
      <Stack direction="row" sx={{ alignItems: "center", justifyContent: "space-between", mb: 2 }}>
        <Typography variant="h5">Labor & Machine Cost Rates</Typography>
        {canManage && <Button variant="contained" onClick={openCreate}>New rate</Button>}
      </Stack>

      {error && <Alert severity="error" sx={{ mb: 2 }}>{error}</Alert>}

      <Stack direction="row" spacing={2} sx={{ mb: 2, flexWrap: "wrap" }}>
        <TextField select size="small" label="Factory" value={factoryId} onChange={(e) => setFactoryId(e.target.value)} sx={{ minWidth: 200 }}>
          <MenuItem value="">All factories</MenuItem>
          {(factories.data ?? []).map((f) => <MenuItem key={f.id} value={f.id}>{f.code} – {f.name}</MenuItem>)}
        </TextField>
        <TextField select size="small" label="Type" value={rateType} onChange={(e) => setRateType(e.target.value as CostRateType | "")} sx={{ minWidth: 160 }}>
          <MenuItem value="">All types</MenuItem>
          <MenuItem value="LABOR">LABOR</MenuItem>
          <MenuItem value="MACHINE">MACHINE</MenuItem>
        </TextField>
        <TextField select size="small" label="Status" value={statusFilter} onChange={(e) => setStatusFilter(e.target.value as CostLifecycleStatus | "")} sx={{ minWidth: 170 }}>
          <MenuItem value="">All statuses</MenuItem>
          <MenuItem value="DRAFT">DRAFT</MenuItem>
          <MenuItem value="SUBMITTED">SUBMITTED</MenuItem>
          <MenuItem value="APPROVED">APPROVED</MenuItem>
          <MenuItem value="EFFECTIVE">EFFECTIVE</MenuItem>
          <MenuItem value="SUPERSEDED">SUPERSEDED</MenuItem>
        </TextField>
      </Stack>

      <TableContainer component={Paper}>
        <Table size="small">
          <TableHead>
            <TableRow>
              <TableCell>Factory</TableCell>
              <TableCell>Type</TableCell>
              <TableCell>Workstation</TableCell>
              <TableCell align="right">Rate / hour</TableCell>
              <TableCell>Currency</TableCell>
              <TableCell>Effective from</TableCell>
              <TableCell>Status</TableCell>
              <TableCell align="right">Actions</TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {(rates.data ?? []).map((r) => (
              <TableRow key={r.id}>
                <TableCell>{factoryName(r.factoryId)}</TableCell>
                <TableCell>{r.rateType}</TableCell>
                <TableCell>{r.workstationCode ?? "Factory default"}</TableCell>
                <TableCell align="right">{r.ratePerHour.toLocaleString()}</TableCell>
                <TableCell>{r.currency}</TableCell>
                <TableCell>{r.effectiveFrom}</TableCell>
                <TableCell>
                  <Chip size="small" label={r.status} color={costStatusColor(r.status)} />
                  {r.rejectionReason && (
                    <Typography variant="caption" color="error" sx={{ display: "block" }}>{r.rejectionReason}</Typography>
                  )}
                </TableCell>
                <TableCell align="right">
                  <Stack direction="row" spacing={1} sx={{ justifyContent: "flex-end" }}>
                    {canManage && r.status === "DRAFT" && (
                      <>
                        <Button size="small" onClick={() => openEdit(r)}>Edit</Button>
                        <Button size="small" variant="outlined" onClick={() => submit.mutate(r.id)}>Submit</Button>
                      </>
                    )}
                    {canApprove && r.status === "SUBMITTED" && (
                      <>
                        <Button size="small" variant="contained" onClick={() => approve.mutate(r.id)}>Approve</Button>
                        <Button size="small" color="error" onClick={() => setRejectTarget(r)}>Reject</Button>
                      </>
                    )}
                  </Stack>
                </TableCell>
              </TableRow>
            ))}
            {rates.data?.length === 0 && (
              <TableRow><TableCell colSpan={8}>No cost rates configured.</TableCell></TableRow>
            )}
          </TableBody>
        </Table>
      </TableContainer>

      <Dialog open={dialogOpen} onClose={() => setDialogOpen(false)} fullWidth maxWidth="sm">
        <DialogTitle>{editing ? "Edit draft cost rate" : "New cost rate"}</DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ mt: 1 }}>
            <TextField select label="Factory" value={targetFactory} disabled={!!editing}
              onChange={(e) => { setFormFactoryId(e.target.value); setFormWorkstationId(""); }}>
              {(factories.data ?? []).map((f) => <MenuItem key={f.id} value={f.id}>{f.code} – {f.name}</MenuItem>)}
            </TextField>
            <TextField select label="Rate type" value={formType} disabled={!!editing}
              onChange={(e) => setFormType(e.target.value as CostRateType)}>
              <MenuItem value="LABOR">LABOR</MenuItem>
              <MenuItem value="MACHINE">MACHINE</MenuItem>
            </TextField>
            {!editing && (
              <TextField select label="Workstation (optional)" value={formWorkstationId}
                onChange={(e) => setFormWorkstationId(e.target.value)}>
                <MenuItem value="">Factory default (all workstations)</MenuItem>
                {(workstations.data ?? []).map((w) => <MenuItem key={w.id} value={w.id}>{w.code} – {w.name}</MenuItem>)}
              </TextField>
            )}
            <TextField label="Rate per hour (IDR)" type="number" value={formRate} onChange={(e) => setFormRate(e.target.value)} />
            <TextField label="Effective from" type="date" value={formEffectiveFrom}
              onChange={(e) => setFormEffectiveFrom(e.target.value)} slotProps={{ inputLabel: { shrink: true } }} />
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setDialogOpen(false)}>Cancel</Button>
          <Button variant="contained" disabled={!targetFactory || !formRate || save.isPending} onClick={() => save.mutate()}>
            {editing ? "Save" : "Create"}
          </Button>
        </DialogActions>
      </Dialog>

      <Dialog open={!!rejectTarget} onClose={() => setRejectTarget(null)} fullWidth maxWidth="xs">
        <DialogTitle>Reject cost rate</DialogTitle>
        <DialogContent>
          <TextField fullWidth label="Rejection reason" value={rejectReason}
            onChange={(e) => setRejectReason(e.target.value)} sx={{ mt: 1 }} />
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setRejectTarget(null)}>Cancel</Button>
          <Button color="error" variant="contained" disabled={!rejectReason.trim() || reject.isPending}
            onClick={() => rejectTarget && reject.mutate({ id: rejectTarget.id, reason: rejectReason.trim() })}>
            Reject
          </Button>
        </DialogActions>
      </Dialog>
    </Box>
  );
}
