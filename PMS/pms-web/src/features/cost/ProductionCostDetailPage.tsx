import { useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Link as RouterLink, useParams } from "react-router-dom";
import {
  Alert, Box, Button, Chip, Dialog, DialogActions, DialogContent, DialogTitle,
  Link, MenuItem, Paper, Stack, Table, TableBody, TableCell, TableContainer,
  TableHead, TableRow, TextField, Typography,
} from "@mui/material";
import PageSkeleton from "../../components/PageSkeleton";
import { useAuthStore } from "../../store/authStore";
import { costApi } from "./api";
import { useProductionCostDetail } from "./hooks";
import type { ActualCostElement, CompletenessComponent } from "./types";

const ELEMENTS: ActualCostElement[] = ["MATERIAL", "LABOR", "MACHINE", "OVERHEAD", "SCRAP"];

const errMsg = (e: unknown) =>
  (e as { response?: { data?: { message?: string } } } | null)?.response?.data?.message ?? "Action failed";

function prodStatusColor(status: string): "warning" | "success" | "secondary" | "default" {
  switch (status) {
    case "PROVISIONAL":
      return "warning";
    case "FINAL":
      return "success";
    case "SUPERSEDED":
      return "secondary";
    default:
      return "default";
  }
}

export default function ProductionCostDetailPage() {
  const { id = "" } = useParams();
  const canOverride = useAuthStore((s) => s.hasPermission("COST_OVERRIDE"));
  const canFinalize = useAuthStore((s) => s.hasPermission("COST_ACTUAL_FINALIZE"));
  const canAdjust = useAuthStore((s) => s.hasPermission("COST_ADJUST"));
  const canAdjustApprove = useAuthStore((s) => s.hasPermission("COST_ADJUST_APPROVE"));
  const myId = useAuthStore((s) => s.profile?.id);
  const qc = useQueryClient();

  const detail = useProductionCostDetail(id);
  const adjustments = useQuery({
    queryKey: ["cost-adjustments", id],
    queryFn: () => costApi.adjustments({ productionCostId: id }),
    enabled: !!id,
  });

  const [error, setError] = useState<string | null>(null);
  const [waiveComp, setWaiveComp] = useState<CompletenessComponent | null>(null);
  const [waiveReason, setWaiveReason] = useState("");

  const [adjOpen, setAdjOpen] = useState(false);
  const [adjReasonCode, setAdjReasonCode] = useState("CORRECTION");
  const [adjReasonText, setAdjReasonText] = useState("");
  const [adjElement, setAdjElement] = useState<ActualCostElement>("MATERIAL");
  const [adjDelta, setAdjDelta] = useState("");

  const [rejectAdjId, setRejectAdjId] = useState<string | null>(null);
  const [rejectReason, setRejectReason] = useState("");

  const invalidate = () => {
    void qc.invalidateQueries({ queryKey: ["production-cost", id] });
    void qc.invalidateQueries({ queryKey: ["production-costs"] });
    void qc.invalidateQueries({ queryKey: ["cost-adjustments", id] });
    void qc.invalidateQueries({ queryKey: ["cost-variances"] });
  };

  const waive = useMutation({
    mutationFn: ({ component, reason }: { component: CompletenessComponent; reason: string }) =>
      costApi.waiveCompleteness(id, { component, reason }),
    onSuccess: () => { setWaiveComp(null); setWaiveReason(""); setError(null); invalidate(); },
    onError: (e) => setError(errMsg(e)),
  });

  const finalize = useMutation({
    mutationFn: () => costApi.finalizeProductionCost(id),
    onSuccess: () => { setError(null); invalidate(); },
    onError: (e) => setError(errMsg(e)),
  });

  const createAdj = useMutation({
    mutationFn: () => costApi.createAdjustment(id, {
      reasonCode: adjReasonCode.trim(),
      reasonText: adjReasonText.trim(),
      elementDeltas: { [adjElement]: Number(adjDelta) },
    }),
    onSuccess: () => { setAdjOpen(false); setAdjReasonText(""); setAdjDelta(""); setError(null); invalidate(); },
    onError: (e) => setError(errMsg(e)),
  });

  const submitAdj = useMutation({
    mutationFn: (adjId: string) => costApi.submitAdjustment(adjId),
    onSuccess: () => { setError(null); invalidate(); },
    onError: (e) => setError(errMsg(e)),
  });

  const approveAdj = useMutation({
    mutationFn: (adjId: string) => costApi.approveAdjustment(adjId),
    onSuccess: () => { setError(null); invalidate(); },
    onError: (e) => setError(errMsg(e)),
  });

  const rejectAdj = useMutation({
    mutationFn: ({ adjId, reason }: { adjId: string; reason: string }) => costApi.rejectAdjustment(adjId, reason),
    onSuccess: () => { setRejectAdjId(null); setRejectReason(""); setError(null); invalidate(); },
    onError: (e) => setError(errMsg(e)),
  });

  if (detail.isLoading) return <PageSkeleton />;
  if (detail.isError || !detail.data) {
    return (
      <Box>
        <Alert severity="warning">Could not load production cost record.</Alert>
        <Link component={RouterLink} to="/costing/production">Back to production costs</Link>
      </Box>
    );
  }

  const d = detail.data;

  return (
    <Box>
      <Link component={RouterLink} to="/costing/production">← Production costs</Link>

      <Stack direction="row" sx={{ alignItems: "center", justifyContent: "space-between", mt: 1, mb: 2 }}>
        <Stack direction="row" spacing={1.5} sx={{ alignItems: "center" }}>
          <Typography variant="h5">{d.woNo} — {d.itemCode ?? d.itemId} v{d.costVersion}</Typography>
          <Chip label={d.status} color={prodStatusColor(d.status)} />
          <Chip size="small" variant="outlined" label={d.scope} />
        </Stack>
        <Stack direction="row" spacing={1}>
          {canFinalize && d.status === "PROVISIONAL" && (
            <Button variant="contained" color="success" disabled={finalize.isPending} onClick={() => finalize.mutate()}>
              Finalize cost
            </Button>
          )}
          {canAdjust && d.status === "FINAL" && (
            <Button variant="outlined" onClick={() => setAdjOpen(true)}>Propose adjustment</Button>
          )}
        </Stack>
      </Stack>

      {error && <Alert severity="error" sx={{ mb: 2 }}>{error}</Alert>}

      <Paper sx={{ p: 2, mb: 3 }}>
        <Stack direction="row" spacing={4} sx={{ flexWrap: "wrap" }}>
          <Box>
            <Typography variant="caption" color="text.secondary">Total amount</Typography>
            <Typography variant="h6">{d.totalAmount.toLocaleString()} {d.currency}</Typography>
          </Box>
          <Box>
            <Typography variant="caption" color="text.secondary">Cost per {d.baseUom}</Typography>
            <Typography variant="h6">{d.costPerBaseUom.toLocaleString()} {d.currency}</Typography>
          </Box>
          <Box>
            <Typography variant="caption" color="text.secondary">Good qty</Typography>
            <Typography variant="body1">{d.qtyGood} {d.baseUom}</Typography>
          </Box>
          {d.lotNo && (
            <Box>
              <Typography variant="caption" color="text.secondary">Lot</Typography>
              <Typography variant="body1">{d.lotNo}</Typography>
            </Box>
          )}
          {d.finalizedAt && (
            <Box>
              <Typography variant="caption" color="text.secondary">Finalized</Typography>
              <Typography variant="body1">{new Date(d.finalizedAt).toLocaleString()}</Typography>
            </Box>
          )}
        </Stack>
      </Paper>

      <Typography variant="h6" sx={{ mb: 1 }}>Cost Breakdown</Typography>
      <TableContainer component={Paper} sx={{ mb: 3 }}>
        <Table size="small">
          <TableHead>
            <TableRow>
              <TableCell>Element</TableCell>
              <TableCell align="right">Total ({d.currency})</TableCell>
              <TableCell align="right">Per {d.baseUom}</TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {d.elements.map((e) => (
              <TableRow key={e.id}>
                <TableCell>{e.costElement}</TableCell>
                <TableCell align="right">{e.amountTotal.toLocaleString()}</TableCell>
                <TableCell align="right">{e.amountPerBaseUom.toLocaleString()}</TableCell>
              </TableRow>
            ))}
            {d.elements.length === 0 && <TableRow><TableCell colSpan={3}>No cost elements posted.</TableCell></TableRow>}
          </TableBody>
        </Table>
      </TableContainer>

      {d.scope === "UNIT" && d.units.length > 0 && (
        <>
          <Typography variant="h6" sx={{ mb: 1 }}>Unit Costs (Serial-level)</Typography>
          <TableContainer component={Paper} sx={{ mb: 3 }}>
            <Table size="small">
              <TableHead><TableRow><TableCell>Serial #</TableCell><TableCell align="right">Unit cost ({d.currency})</TableCell></TableRow></TableHead>
              <TableBody>
                {d.units.map((u) => (
                  <TableRow key={u.id}>
                    <TableCell>{u.serialNo}</TableCell>
                    <TableCell align="right">{u.unitCost.toLocaleString()}</TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          </TableContainer>
        </>
      )}

      <Typography variant="h6" sx={{ mb: 1 }}>Completeness Checklist</Typography>
      <TableContainer component={Paper} sx={{ mb: 3 }}>
        <Table size="small">
          <TableHead>
            <TableRow>
              <TableCell>Component</TableCell>
              <TableCell>State</TableCell>
              <TableCell>Waive reason</TableCell>
              <TableCell align="right">Actions</TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {d.completeness.map((c) => (
              <TableRow key={c.id}>
                <TableCell>{c.component}</TableCell>
                <TableCell>
                  <Chip size="small" label={c.state}
                    color={c.state === "COMPLETE" ? "success" : c.state === "WAIVED" ? "info" : "warning"} />
                </TableCell>
                <TableCell>{c.waiveReason ?? "–"}</TableCell>
                <TableCell align="right">
                  {canOverride && d.status === "PROVISIONAL" && c.state === "PENDING" && (
                    <Button size="small" onClick={() => setWaiveComp(c.component)}>Waive</Button>
                  )}
                </TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      </TableContainer>

      {d.variances.length > 0 && (
        <>
          <Typography variant="h6" sx={{ mb: 1 }}>Production Variances vs Standard</Typography>
          <TableContainer component={Paper} sx={{ mb: 3 }}>
            <Table size="small">
              <TableHead>
                <TableRow>
                  <TableCell>Element</TableCell>
                  <TableCell>Variance type</TableCell>
                  <TableCell align="right">Standard</TableCell>
                  <TableCell align="right">Actual</TableCell>
                  <TableCell align="right">Variance</TableCell>
                  <TableCell>Outcome</TableCell>
                </TableRow>
              </TableHead>
              <TableBody>
                {d.variances.map((v) => (
                  <TableRow key={v.id}>
                    <TableCell>{v.costElement}</TableCell>
                    <TableCell>{v.varianceType}</TableCell>
                    <TableCell align="right">{v.standardAmount.toLocaleString()}</TableCell>
                    <TableCell align="right">{v.actualAmount.toLocaleString()}</TableCell>
                    <TableCell align="right">{v.varianceAmount.toLocaleString()}</TableCell>
                    <TableCell>
                      <Chip size="small" label={v.favourable ? "Favourable" : "Unfavourable"}
                        color={v.favourable ? "success" : "error"} />
                    </TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          </TableContainer>
        </>
      )}

      <Typography variant="h6" sx={{ mb: 1 }}>Post-Finalization Adjustments</Typography>
      <TableContainer component={Paper}>
        <Table size="small">
          <TableHead>
            <TableRow>
              <TableCell>Reason</TableCell>
              <TableCell>Deltas</TableCell>
              <TableCell>Status</TableCell>
              <TableCell align="right">Actions</TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {(adjustments.data ?? []).map((a) => (
              <TableRow key={a.id}>
                <TableCell>{a.reasonCode}: {a.reasonText}</TableCell>
                <TableCell>{JSON.stringify(a.elementDeltas)}</TableCell>
                <TableCell>
                  <Chip size="small" label={a.status} />
                  {a.resultingCostVersion && ` (→ v${a.resultingCostVersion})`}
                </TableCell>
                <TableCell align="right">
                  <Stack direction="row" spacing={1} sx={{ justifyContent: "flex-end" }}>
                    {canAdjust && a.status === "DRAFT" && (
                      <Button size="small" variant="outlined" onClick={() => submitAdj.mutate(a.id)}>Submit</Button>
                    )}
                    {canAdjustApprove && a.status === "SUBMITTED" && a.preparedBy !== myId && (
                      <>
                        <Button size="small" variant="contained" onClick={() => approveAdj.mutate(a.id)}>Approve</Button>
                        <Button size="small" color="error" onClick={() => setRejectAdjId(a.id)}>Reject</Button>
                      </>
                    )}
                  </Stack>
                </TableCell>
              </TableRow>
            ))}
            {adjustments.data?.length === 0 && <TableRow><TableCell colSpan={4}>No adjustments.</TableCell></TableRow>}
          </TableBody>
        </Table>
      </TableContainer>

      <Dialog open={!!waiveComp} onClose={() => setWaiveComp(null)} fullWidth maxWidth="xs">
        <DialogTitle>Waive {waiveComp}</DialogTitle>
        <DialogContent>
          <TextField fullWidth label="Override reason" value={waiveReason}
            onChange={(e) => setWaiveReason(e.target.value)} sx={{ mt: 1 }} />
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setWaiveComp(null)}>Cancel</Button>
          <Button variant="contained" disabled={!waiveReason.trim() || waive.isPending}
            onClick={() => waiveComp && waive.mutate({ component: waiveComp, reason: waiveReason.trim() })}>
            Confirm waive
          </Button>
        </DialogActions>
      </Dialog>

      <Dialog open={adjOpen} onClose={() => setAdjOpen(false)} fullWidth maxWidth="xs">
        <DialogTitle>New cost adjustment</DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ mt: 1 }}>
            <TextField label="Reason code" value={adjReasonCode} onChange={(e) => setAdjReasonCode(e.target.value)} />
            <TextField label="Reason description" value={adjReasonText} onChange={(e) => setAdjReasonText(e.target.value)} />
            <TextField select label="Cost element" value={adjElement}
              onChange={(e) => setAdjElement(e.target.value as ActualCostElement)}>
              {ELEMENTS.map((el) => <MenuItem key={el} value={el}>{el}</MenuItem>)}
            </TextField>
            <TextField label="Delta amount (IDR)" type="number" value={adjDelta} onChange={(e) => setAdjDelta(e.target.value)} />
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setAdjOpen(false)}>Cancel</Button>
          <Button variant="contained" disabled={!adjReasonCode.trim() || !adjReasonText.trim() || !adjDelta || createAdj.isPending}
            onClick={() => createAdj.mutate()}>
            Save draft
          </Button>
        </DialogActions>
      </Dialog>

      <Dialog open={!!rejectAdjId} onClose={() => setRejectAdjId(null)} fullWidth maxWidth="xs">
        <DialogTitle>Reject adjustment</DialogTitle>
        <DialogContent>
          <TextField fullWidth label="Rejection reason" value={rejectReason}
            onChange={(e) => setRejectReason(e.target.value)} sx={{ mt: 1 }} />
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setRejectAdjId(null)}>Cancel</Button>
          <Button color="error" variant="contained" disabled={!rejectReason.trim() || rejectAdj.isPending}
            onClick={() => rejectAdjId && rejectAdj.mutate({ adjId: rejectAdjId, reason: rejectReason.trim() })}>
            Reject
          </Button>
        </DialogActions>
      </Dialog>
    </Box>
  );
}
