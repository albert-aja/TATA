import { useState } from "react";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { Link as RouterLink, useParams } from "react-router-dom";
import {
  Alert, Box, Button, Chip, Dialog, DialogActions, DialogContent, DialogTitle,
  Link, Paper, Stack, Table, TableBody, TableCell, TableContainer, TableHead,
  TableRow, TextField, Typography,
} from "@mui/material";
import PageSkeleton from "../../components/PageSkeleton";
import { useAuthStore } from "../../store/authStore";
import { costApi } from "./api";
import { costStatusColor, useStandardDetail } from "./hooks";

const errMsg = (e: unknown) =>
  (e as { response?: { data?: { message?: string } } } | null)?.response?.data?.message ?? "Action failed";

export default function StandardCostDetailPage() {
  const { id = "" } = useParams();
  const canPrepare = useAuthStore((s) => s.hasPermission("COST_STD_PREPARE"));
  const canApprove = useAuthStore((s) => s.hasPermission("COST_STD_APPROVE"));
  const qc = useQueryClient();

  const detail = useStandardDetail(id);
  const [error, setError] = useState<string | null>(null);
  const [rejectOpen, setRejectOpen] = useState(false);
  const [rejectReason, setRejectReason] = useState("");

  const invalidate = () => {
    void qc.invalidateQueries({ queryKey: ["cost-standard", id] });
    void qc.invalidateQueries({ queryKey: ["cost-standards"] });
  };

  const submit = useMutation({
    mutationFn: () => costApi.submitStandard(id),
    onSuccess: () => { setError(null); invalidate(); },
    onError: (e) => setError(errMsg(e)),
  });

  const approve = useMutation({
    mutationFn: () => costApi.approveStandard(id),
    onSuccess: () => { setError(null); invalidate(); },
    onError: (e) => setError(errMsg(e)),
  });

  const reject = useMutation({
    mutationFn: (reason: string) => costApi.rejectStandard(id, reason),
    onSuccess: () => { setRejectOpen(false); setRejectReason(""); setError(null); invalidate(); },
    onError: (e) => setError(errMsg(e)),
  });

  if (detail.isLoading) return <PageSkeleton />;
  if (detail.isError || !detail.data) {
    return (
      <Box>
        <Alert severity="warning">Could not load standard cost revision.</Alert>
        <Link component={RouterLink} to="/costing/standards">Back to standard costs</Link>
      </Box>
    );
  }

  const d = detail.data;

  return (
    <Box>
      <Link component={RouterLink} to="/costing/standards">← Standard costs</Link>

      <Stack direction="row" sx={{ alignItems: "center", justifyContent: "space-between", mt: 1, mb: 2 }}>
        <Stack direction="row" spacing={1.5} sx={{ alignItems: "center" }}>
          <Typography variant="h5">{d.itemCode ?? d.itemId} — Rev #{d.revisionNo}</Typography>
          <Chip label={d.status} color={costStatusColor(d.status)} />
          <Chip size="small" variant="outlined" label={d.kind} />
          <Chip size="small" variant="outlined" label={d.costingBasis} />
        </Stack>
        <Stack direction="row" spacing={1}>
          {canPrepare && d.status === "DRAFT" && (
            <Button variant="contained" disabled={submit.isPending} onClick={() => submit.mutate()}>Submit</Button>
          )}
          {canApprove && d.status === "SUBMITTED" && (
            <>
              <Button variant="contained" color="success" disabled={approve.isPending} onClick={() => approve.mutate()}>Approve</Button>
              <Button variant="outlined" color="error" onClick={() => setRejectOpen(true)}>Reject</Button>
            </>
          )}
        </Stack>
      </Stack>

      {error && <Alert severity="error" sx={{ mb: 2 }}>{error}</Alert>}
      {d.rejectionReason && (
        <Alert severity="warning" sx={{ mb: 2 }}>Last rejection reason: {d.rejectionReason}</Alert>
      )}

      <Paper sx={{ p: 2, mb: 3 }}>
        <Stack direction="row" spacing={4} sx={{ flexWrap: "wrap" }}>
          <Box>
            <Typography variant="caption" color="text.secondary">Total per {d.baseUom}</Typography>
            <Typography variant="h6">{d.totalPerBaseUom.toLocaleString()} {d.currency}</Typography>
          </Box>
          <Box>
            <Typography variant="caption" color="text.secondary">Effective from</Typography>
            <Typography variant="body1">{d.effectiveFrom}</Typography>
          </Box>
          <Box>
            <Typography variant="caption" color="text.secondary">Lot size basis</Typography>
            <Typography variant="body1">{d.lotSizeBasis} {d.baseUom}</Typography>
          </Box>
          {d.publishedAt && (
            <Box>
              <Typography variant="caption" color="text.secondary">Published</Typography>
              <Typography variant="body1">{new Date(d.publishedAt).toLocaleString()}</Typography>
            </Box>
          )}
          {d.contentHash && (
            <Box>
              <Typography variant="caption" color="text.secondary">Content hash</Typography>
              <Typography variant="body2" sx={{ fontFamily: "monospace" }}>{d.contentHash.slice(0, 16)}…</Typography>
            </Box>
          )}
        </Stack>
      </Paper>

      <Typography variant="h6" sx={{ mb: 1 }}>Cost Elements</Typography>
      <TableContainer component={Paper} sx={{ mb: 3 }}>
        <Table size="small">
          <TableHead>
            <TableRow>
              <TableCell>#</TableCell>
              <TableCell>Element</TableCell>
              <TableCell>Component / Operation / Pool</TableCell>
              <TableCell>Source</TableCell>
              <TableCell align="right">Qty per base</TableCell>
              <TableCell align="right">Unit price / rate</TableCell>
              <TableCell align="right">Amount ({d.currency})</TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {d.elements.map((e) => (
              <TableRow key={e.id}>
                <TableCell>{e.lineNo}</TableCell>
                <TableCell>{e.costElement}</TableCell>
                <TableCell>
                  {e.componentItemCode
                    ? `${e.componentItemCode} — ${e.componentItemName ?? ""}`
                    : (e.rtgOperationRef ?? "–")}
                </TableCell>
                <TableCell>{e.priceSource}</TableCell>
                <TableCell align="right">{e.qtyPerBase}</TableCell>
                <TableCell align="right">{e.unitPriceOrRate.toLocaleString()}</TableCell>
                <TableCell align="right">{e.amountPerBaseUom.toLocaleString()}</TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      </TableContainer>

      <Typography variant="h6" sx={{ mb: 1 }}>Lifecycle History</Typography>
      <TableContainer component={Paper}>
        <Table size="small">
          <TableHead>
            <TableRow>
              <TableCell>At</TableCell>
              <TableCell>From</TableCell>
              <TableCell>To</TableCell>
              <TableCell>Reason</TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {d.history.map((h) => (
              <TableRow key={h.id}>
                <TableCell>{new Date(h.at).toLocaleString()}</TableCell>
                <TableCell>{h.fromStatus ?? "–"}</TableCell>
                <TableCell>{h.toStatus}</TableCell>
                <TableCell>{h.reason ?? "–"}</TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      </TableContainer>

      <Dialog open={rejectOpen} onClose={() => setRejectOpen(false)} fullWidth maxWidth="xs">
        <DialogTitle>Reject standard cost revision</DialogTitle>
        <DialogContent>
          <TextField fullWidth label="Rejection reason" value={rejectReason}
            onChange={(e) => setRejectReason(e.target.value)} sx={{ mt: 1 }} />
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setRejectOpen(false)}>Cancel</Button>
          <Button color="error" variant="contained" disabled={!rejectReason.trim() || reject.isPending}
            onClick={() => reject.mutate(rejectReason.trim())}>
            Reject
          </Button>
        </DialogActions>
      </Dialog>
    </Box>
  );
}
