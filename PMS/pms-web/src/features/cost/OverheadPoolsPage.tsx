import { useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import {
  Alert, Box, Button, Chip, Dialog, DialogActions, DialogContent, DialogTitle,
  MenuItem, Paper, Stack, Table, TableBody, TableCell, TableContainer, TableHead,
  TableRow, TextField, Typography,
} from "@mui/material";
import { useAuthStore } from "../../store/authStore";
import { orgApi } from "../org/api";
import { costApi } from "./api";
import { costStatusColor, useOverheadPools, useOverheadRules } from "./hooks";
import type { OverheadAllocationBasis, OverheadPool, OverheadRule } from "./types";

const BASIS_OPTIONS: OverheadAllocationBasis[] = [
  "LABOR_HOURS",
  "MACHINE_HOURS",
  "PRODUCTION_QTY",
  "DIRECT_LABOR_COST",
  "DIRECT_MATERIAL_COST",
];

const errMsg = (e: unknown) =>
  (e as { response?: { data?: { message?: string } } } | null)?.response?.data?.message ?? "Operation failed";

export default function OverheadPoolsPage() {
  const canConfig = useAuthStore((s) => s.hasPermission("COST_OVERHEAD_CONFIG"));
  const canApprove = useAuthStore((s) => s.hasPermission("COST_STD_APPROVE"));
  const qc = useQueryClient();

  const [factoryId, setFactoryId] = useState("");
  const [selectedPoolId, setSelectedPoolId] = useState("");
  const [error, setError] = useState<string | null>(null);

  const [poolDialog, setPoolDialog] = useState(false);
  const [poolFactoryId, setPoolFactoryId] = useState("");
  const [poolCode, setPoolCode] = useState("");
  const [poolName, setPoolName] = useState("");

  const [ruleDialog, setRuleDialog] = useState(false);
  const [rulePool, setRulePool] = useState<OverheadPool | null>(null);
  const [editingRule, setEditingRule] = useState<OverheadRule | null>(null);
  const [basis, setBasis] = useState<OverheadAllocationBasis>("LABOR_HOURS");
  const [ratePerBasis, setRatePerBasis] = useState("");
  const [effectiveFrom, setEffectiveFrom] = useState(new Date().toISOString().slice(0, 10));

  const [rejectTarget, setRejectTarget] = useState<OverheadRule | null>(null);
  const [rejectReason, setRejectReason] = useState("");

  const factories = useQuery({ queryKey: ["factories"], queryFn: orgApi.factories });
  const pools = useOverheadPools(factoryId || undefined);
  const rules = useOverheadRules({
    factoryId: factoryId || undefined,
    poolId: selectedPoolId || undefined,
  });

  const invalidate = () => {
    void qc.invalidateQueries({ queryKey: ["overhead-pools"] });
    void qc.invalidateQueries({ queryKey: ["overhead-rules"] });
  };

  const createPool = useMutation({
    mutationFn: () => costApi.createOverheadPool({
      factoryId: poolFactoryId || factoryId || factories.data?.[0]?.id || "",
      code: poolCode.trim(),
      name: poolName.trim(),
    }),
    onSuccess: () => {
      setPoolDialog(false);
      setPoolCode("");
      setPoolName("");
      setError(null);
      invalidate();
    },
    onError: (e) => setError(errMsg(e)),
  });

  const togglePool = useMutation({
    mutationFn: ({ id, active }: { id: string; active: boolean }) => costApi.setOverheadPoolActive(id, active),
    onSuccess: () => { setError(null); invalidate(); },
    onError: (e) => setError(errMsg(e)),
  });

  const saveRule = useMutation({
    mutationFn: () => {
      const payload = {
        allocationBasis: basis,
        ratePerBasisUnit: Number(ratePerBasis),
        currency: "IDR",
        effectiveFrom,
      };
      if (editingRule) return costApi.updateOverheadRule(editingRule.id, payload);
      return costApi.createOverheadRule(rulePool!.id, payload);
    },
    onSuccess: () => {
      setRuleDialog(false);
      setRulePool(null);
      setEditingRule(null);
      setError(null);
      invalidate();
    },
    onError: (e) => setError(errMsg(e)),
  });

  const submitRule = useMutation({
    mutationFn: (id: string) => costApi.submitOverheadRule(id),
    onSuccess: () => { setError(null); invalidate(); },
    onError: (e) => setError(errMsg(e)),
  });

  const approveRule = useMutation({
    mutationFn: (id: string) => costApi.approveOverheadRule(id),
    onSuccess: () => { setError(null); invalidate(); },
    onError: (e) => setError(errMsg(e)),
  });

  const rejectRule = useMutation({
    mutationFn: ({ id, reason }: { id: string; reason: string }) => costApi.rejectOverheadRule(id, reason),
    onSuccess: () => { setRejectTarget(null); setRejectReason(""); setError(null); invalidate(); },
    onError: (e) => setError(errMsg(e)),
  });

  const openNewRule = (p: OverheadPool) => {
    setRulePool(p);
    setEditingRule(null);
    setBasis("LABOR_HOURS");
    setRatePerBasis("");
    setEffectiveFrom(new Date().toISOString().slice(0, 10));
    setRuleDialog(true);
  };

  const openEditRule = (r: OverheadRule) => {
    setEditingRule(r);
    setRulePool(null);
    setBasis(r.allocationBasis);
    setRatePerBasis(String(r.ratePerBasisUnit));
    setEffectiveFrom(r.effectiveFrom);
    setRuleDialog(true);
  };

  const factoryName = (fid: string) => factories.data?.find((f) => f.id === fid)?.name ?? fid;

  return (
    <Box>
      <Stack direction="row" sx={{ alignItems: "center", justifyContent: "space-between", mb: 2 }}>
        <Typography variant="h5">Overhead Pools & Allocation Rules</Typography>
        {canConfig && (
          <Button variant="contained" onClick={() => { setPoolFactoryId(factoryId || factories.data?.[0]?.id || ""); setPoolDialog(true); }}>
            New overhead pool
          </Button>
        )}
      </Stack>

      {error && <Alert severity="error" sx={{ mb: 2 }}>{error}</Alert>}

      <Stack direction="row" spacing={2} sx={{ mb: 2 }}>
        <TextField select size="small" label="Factory" value={factoryId}
          onChange={(e) => { setFactoryId(e.target.value); setSelectedPoolId(""); }} sx={{ minWidth: 220 }}>
          <MenuItem value="">All factories</MenuItem>
          {(factories.data ?? []).map((f) => <MenuItem key={f.id} value={f.id}>{f.code} – {f.name}</MenuItem>)}
        </TextField>
      </Stack>

      <Typography variant="h6" sx={{ mb: 1 }}>Pools</Typography>
      <TableContainer component={Paper} sx={{ mb: 3 }}>
        <Table size="small">
          <TableHead>
            <TableRow>
              <TableCell>Factory</TableCell>
              <TableCell>Code</TableCell>
              <TableCell>Name</TableCell>
              <TableCell>Status</TableCell>
              <TableCell align="right">Actions</TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {(pools.data ?? []).map((p) => (
              <TableRow key={p.id} selected={selectedPoolId === p.id}>
                <TableCell>{factoryName(p.factoryId)}</TableCell>
                <TableCell>{p.code}</TableCell>
                <TableCell>{p.name}</TableCell>
                <TableCell><Chip size="small" label={p.active ? "Active" : "Inactive"} color={p.active ? "success" : "default"} /></TableCell>
                <TableCell align="right">
                  <Stack direction="row" spacing={1} sx={{ justifyContent: "flex-end" }}>
                    <Button size="small" onClick={() => setSelectedPoolId(selectedPoolId === p.id ? "" : p.id)}>
                      {selectedPoolId === p.id ? "Show all rules" : "Filter rules"}
                    </Button>
                    {canConfig && p.active && <Button size="small" variant="outlined" onClick={() => openNewRule(p)}>Add rule</Button>}
                    {canConfig && (
                      <Button size="small" onClick={() => togglePool.mutate({ id: p.id, active: !p.active })}>
                        {p.active ? "Deactivate" : "Activate"}
                      </Button>
                    )}
                  </Stack>
                </TableCell>
              </TableRow>
            ))}
            {pools.data?.length === 0 && <TableRow><TableCell colSpan={5}>No overhead pools.</TableCell></TableRow>}
          </TableBody>
        </Table>
      </TableContainer>

      <Typography variant="h6" sx={{ mb: 1 }}>Allocation Rules</Typography>
      <TableContainer component={Paper}>
        <Table size="small">
          <TableHead>
            <TableRow>
              <TableCell>Pool</TableCell>
              <TableCell>Rule #</TableCell>
              <TableCell>Allocation basis</TableCell>
              <TableCell align="right">Rate / basis unit</TableCell>
              <TableCell>Effective from</TableCell>
              <TableCell>Status</TableCell>
              <TableCell align="right">Actions</TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {(rules.data ?? []).map((r) => (
              <TableRow key={r.id}>
                <TableCell>{r.poolCode} – {r.poolName}</TableCell>
                <TableCell>#{r.ruleNo}</TableCell>
                <TableCell>{r.allocationBasis}</TableCell>
                <TableCell align="right">{r.ratePerBasisUnit} {r.currency}</TableCell>
                <TableCell>{r.effectiveFrom}</TableCell>
                <TableCell>
                  <Chip size="small" label={r.status} color={costStatusColor(r.status)} />
                  {r.rejectionReason && <Typography variant="caption" color="error" sx={{ display: "block" }}>{r.rejectionReason}</Typography>}
                </TableCell>
                <TableCell align="right">
                  <Stack direction="row" spacing={1} sx={{ justifyContent: "flex-end" }}>
                    {canConfig && r.status === "DRAFT" && (
                      <>
                        <Button size="small" onClick={() => openEditRule(r)}>Edit</Button>
                        <Button size="small" variant="outlined" onClick={() => submitRule.mutate(r.id)}>Submit</Button>
                      </>
                    )}
                    {canApprove && r.status === "SUBMITTED" && (
                      <>
                        <Button size="small" variant="contained" onClick={() => approveRule.mutate(r.id)}>Approve</Button>
                        <Button size="small" color="error" onClick={() => setRejectTarget(r)}>Reject</Button>
                      </>
                    )}
                  </Stack>
                </TableCell>
              </TableRow>
            ))}
            {rules.data?.length === 0 && <TableRow><TableCell colSpan={7}>No allocation rules.</TableCell></TableRow>}
          </TableBody>
        </Table>
      </TableContainer>

      <Dialog open={poolDialog} onClose={() => setPoolDialog(false)} fullWidth maxWidth="xs">
        <DialogTitle>New overhead pool</DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ mt: 1 }}>
            <TextField select label="Factory" value={poolFactoryId || factories.data?.[0]?.id || ""}
              onChange={(e) => setPoolFactoryId(e.target.value)}>
              {(factories.data ?? []).map((f) => <MenuItem key={f.id} value={f.id}>{f.code} – {f.name}</MenuItem>)}
            </TextField>
            <TextField label="Code" value={poolCode} onChange={(e) => setPoolCode(e.target.value)} />
            <TextField label="Name" value={poolName} onChange={(e) => setPoolName(e.target.value)} />
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setPoolDialog(false)}>Cancel</Button>
          <Button variant="contained" disabled={!poolCode.trim() || !poolName.trim() || createPool.isPending}
            onClick={() => createPool.mutate()}>
            Create pool
          </Button>
        </DialogActions>
      </Dialog>

      <Dialog open={ruleDialog} onClose={() => setRuleDialog(false)} fullWidth maxWidth="xs">
        <DialogTitle>{editingRule ? `Edit rule #${editingRule.ruleNo}` : `New rule for ${rulePool?.code ?? ""}`}</DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ mt: 1 }}>
            <TextField select label="Allocation basis" value={basis}
              onChange={(e) => setBasis(e.target.value as OverheadAllocationBasis)}>
              {BASIS_OPTIONS.map((b) => <MenuItem key={b} value={b}>{b}</MenuItem>)}
            </TextField>
            <TextField label="Rate per basis unit (IDR)" type="number" value={ratePerBasis}
              onChange={(e) => setRatePerBasis(e.target.value)} />
            <TextField label="Effective from" type="date" value={effectiveFrom}
              onChange={(e) => setEffectiveFrom(e.target.value)} slotProps={{ inputLabel: { shrink: true } }} />
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setRuleDialog(false)}>Cancel</Button>
          <Button variant="contained" disabled={!ratePerBasis || saveRule.isPending} onClick={() => saveRule.mutate()}>
            {editingRule ? "Save" : "Create"}
          </Button>
        </DialogActions>
      </Dialog>

      <Dialog open={!!rejectTarget} onClose={() => setRejectTarget(null)} fullWidth maxWidth="xs">
        <DialogTitle>Reject allocation rule</DialogTitle>
        <DialogContent>
          <TextField fullWidth label="Rejection reason" value={rejectReason}
            onChange={(e) => setRejectReason(e.target.value)} sx={{ mt: 1 }} />
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setRejectTarget(null)}>Cancel</Button>
          <Button color="error" variant="contained" disabled={!rejectReason.trim() || rejectRule.isPending}
            onClick={() => rejectTarget && rejectRule.mutate({ id: rejectTarget.id, reason: rejectReason.trim() })}>
            Reject
          </Button>
        </DialogActions>
      </Dialog>
    </Box>
  );
}
