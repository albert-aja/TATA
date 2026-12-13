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
import { costApi } from "./api";
import { costStatusColor, useStandards } from "./hooks";
import type { CostLifecycleStatus, CostPriceSource, CostingBasis } from "./types";

const errMsg = (e: unknown) =>
  (e as { response?: { data?: { message?: string } } } | null)?.response?.data?.message ?? "Operation failed";

export default function StandardCostListPage() {
  const canPrepare = useAuthStore((s) => s.hasPermission("COST_STD_PREPARE"));
  const navigate = useNavigate();
  const qc = useQueryClient();

  const [factoryId, setFactoryId] = useState("");
  const [statusFilter, setStatusFilter] = useState<CostLifecycleStatus | "">("");
  const [error, setError] = useState<string | null>(null);

  const [rollupOpen, setRollupOpen] = useState(false);
  const [ruFactoryId, setRuFactoryId] = useState("");
  const [ruItemId, setRuItemId] = useState("");
  const [ruEffectiveFrom, setRuEffectiveFrom] = useState(new Date().toISOString().slice(0, 10));
  const [ruBasis, setRuBasis] = useState<CostingBasis>("MANUFACTURED");
  const [ruLotSize, setRuLotSize] = useState("100");
  const [ruPricesText, setRuPricesText] = useState("");

  const [manualOpen, setManualOpen] = useState(false);
  const [manFactoryId, setManFactoryId] = useState("");
  const [manItemId, setManItemId] = useState("");
  const [manEffectiveFrom, setManEffectiveFrom] = useState(new Date().toISOString().slice(0, 10));
  const [manQty, setManQty] = useState("1");
  const [manRate, setManRate] = useState("");
  const [manReason, setManReason] = useState("");

  const factories = useQuery({ queryKey: ["factories"], queryFn: orgApi.factories });
  const items = useQuery({
    queryKey: ["items-for-cost"],
    queryFn: () => itemsApi.list({ status: "ACTIVE" }),
    enabled: rollupOpen || manualOpen,
  });

  const standards = useStandards({
    factoryId: factoryId || undefined,
    status: statusFilter || undefined,
  });

  const rollup = useMutation({
    mutationFn: () => {
      const componentPrices: Record<string, { unitPrice: number; priceSource?: CostPriceSource }> = {};
      for (const rawLine of ruPricesText.split("\n")) {
        const line = rawLine.trim();
        if (!line) continue;
        const [compId, priceStr] = line.split(/[=:,]/).map((s) => s.trim());
        if (compId && priceStr && !Number.isNaN(Number(priceStr))) {
          componentPrices[compId] = { unitPrice: Number(priceStr), priceSource: "MANUAL" };
        }
      }
      return costApi.rollupStandard({
        factoryId: ruFactoryId || factoryId || factories.data?.[0]?.id || "",
        itemId: ruItemId,
        effectiveFrom: ruEffectiveFrom,
        costingBasis: ruBasis,
        lotSizeBasis: Number(ruLotSize) || 1,
        currency: "IDR",
        componentPrices,
      });
    },
    onSuccess: (detail) => {
      setRollupOpen(false);
      setError(null);
      void qc.invalidateQueries({ queryKey: ["cost-standards"] });
      navigate(`/costing/standards/${detail.revisionId}`);
    },
    onError: (e) => setError(errMsg(e)),
  });

  const createManual = useMutation({
    mutationFn: () => costApi.createStandard({
      factoryId: manFactoryId || factoryId || factories.data?.[0]?.id || "",
      itemId: manItemId,
      effectiveFrom: manEffectiveFrom,
      kind: "REVISION",
      costingBasis: "MANUFACTURED",
      reason: manReason.trim() || undefined,
      elements: [{
        costElement: "MATERIAL",
        qtyPerBase: Number(manQty) || 1,
        unitPriceOrRate: Number(manRate) || 0,
        priceSource: "MANUAL",
      }],
    }),
    onSuccess: (detail) => {
      setManualOpen(false);
      setError(null);
      void qc.invalidateQueries({ queryKey: ["cost-standards"] });
      navigate(`/costing/standards/${detail.revisionId}`);
    },
    onError: (e) => setError(errMsg(e)),
  });

  const factoryName = (fid: string) => factories.data?.find((f) => f.id === fid)?.name ?? fid;

  return (
    <Box>
      <Stack direction="row" sx={{ alignItems: "center", justifyContent: "space-between", mb: 2 }}>
        <Typography variant="h5">Standard Cost Revisions</Typography>
        {canPrepare && (
          <Stack direction="row" spacing={1}>
            <Button variant="outlined" onClick={() => { setManFactoryId(factoryId || factories.data?.[0]?.id || ""); setManualOpen(true); }}>
              New manual revision
            </Button>
            <Button variant="contained" onClick={() => { setRuFactoryId(factoryId || factories.data?.[0]?.id || ""); setRollupOpen(true); }}>
              Roll up from BOM
            </Button>
          </Stack>
        )}
      </Stack>

      {error && <Alert severity="error" sx={{ mb: 2 }}>{error}</Alert>}

      <Stack direction="row" spacing={2} sx={{ mb: 2 }}>
        <TextField select size="small" label="Factory" value={factoryId} onChange={(e) => setFactoryId(e.target.value)} sx={{ minWidth: 200 }}>
          <MenuItem value="">All factories</MenuItem>
          {(factories.data ?? []).map((f) => <MenuItem key={f.id} value={f.id}>{f.code} – {f.name}</MenuItem>)}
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
              <TableCell>Item</TableCell>
              <TableCell>Factory</TableCell>
              <TableCell>Rev #</TableCell>
              <TableCell>Kind</TableCell>
              <TableCell>Basis</TableCell>
              <TableCell>Effective from</TableCell>
              <TableCell align="right">Total / base UoM</TableCell>
              <TableCell>Status</TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {(standards.data ?? []).map((s) => (
              <TableRow key={s.revisionId} hover>
                <TableCell>
                  <Link component={RouterLink} to={`/costing/standards/${s.revisionId}`}>
                    {s.itemCode ?? s.itemId} — {s.itemName ?? ""}
                  </Link>
                </TableCell>
                <TableCell>{factoryName(s.factoryId)}</TableCell>
                <TableCell>#{s.revisionNo}</TableCell>
                <TableCell>{s.kind}</TableCell>
                <TableCell>{s.costingBasis}</TableCell>
                <TableCell>{s.effectiveFrom}</TableCell>
                <TableCell align="right">{s.totalPerBaseUom.toLocaleString()} {s.currency}/{s.baseUom}</TableCell>
                <TableCell><Chip size="small" label={s.status} color={costStatusColor(s.status)} /></TableCell>
              </TableRow>
            ))}
            {standards.data?.length === 0 && (
              <TableRow><TableCell colSpan={8}>No standard cost revisions yet.</TableCell></TableRow>
            )}
          </TableBody>
        </Table>
      </TableContainer>

      <Dialog open={rollupOpen} onClose={() => setRollupOpen(false)} fullWidth maxWidth="sm">
        <DialogTitle>Roll up standard cost from BOM & Routing</DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ mt: 1 }}>
            <TextField select label="Factory" value={ruFactoryId || factories.data?.[0]?.id || ""}
              onChange={(e) => setRuFactoryId(e.target.value)}>
              {(factories.data ?? []).map((f) => <MenuItem key={f.id} value={f.id}>{f.code} – {f.name}</MenuItem>)}
            </TextField>
            <TextField select label="Item" value={ruItemId} onChange={(e) => setRuItemId(e.target.value)}>
              {(items.data ?? []).map((i) => <MenuItem key={i.id} value={i.id}>{i.code} – {i.name}</MenuItem>)}
            </TextField>
            <TextField select label="Costing basis" value={ruBasis} onChange={(e) => setRuBasis(e.target.value as CostingBasis)}>
              <MenuItem value="MANUFACTURED">MANUFACTURED</MenuItem>
              <MenuItem value="ASSEMBLED">ASSEMBLED</MenuItem>
            </TextField>
            <TextField label="Lot size basis" type="number" value={ruLotSize} onChange={(e) => setRuLotSize(e.target.value)} />
            <TextField label="Effective from" type="date" value={ruEffectiveFrom}
              onChange={(e) => setRuEffectiveFrom(e.target.value)} slotProps={{ inputLabel: { shrink: true } }} />
            <TextField multiline minRows={3} label="Component price overrides (optional, componentId=unitPrice per line)"
              value={ruPricesText} onChange={(e) => setRuPricesText(e.target.value)} />
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setRollupOpen(false)}>Cancel</Button>
          <Button variant="contained" disabled={!ruItemId || rollup.isPending} onClick={() => rollup.mutate()}>
            Roll up draft
          </Button>
        </DialogActions>
      </Dialog>

      <Dialog open={manualOpen} onClose={() => setManualOpen(false)} fullWidth maxWidth="sm">
        <DialogTitle>New manual standard cost draft</DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ mt: 1 }}>
            <TextField select label="Factory" value={manFactoryId || factories.data?.[0]?.id || ""}
              onChange={(e) => setManFactoryId(e.target.value)}>
              {(factories.data ?? []).map((f) => <MenuItem key={f.id} value={f.id}>{f.code} – {f.name}</MenuItem>)}
            </TextField>
            <TextField select label="Item" value={manItemId} onChange={(e) => setManItemId(e.target.value)}>
              {(items.data ?? []).map((i) => <MenuItem key={i.id} value={i.id}>{i.code} – {i.name}</MenuItem>)}
            </TextField>
            <TextField label="Effective from" type="date" value={manEffectiveFrom}
              onChange={(e) => setManEffectiveFrom(e.target.value)} slotProps={{ inputLabel: { shrink: true } }} />
            <TextField label="Qty per base" type="number" value={manQty} onChange={(e) => setManQty(e.target.value)} />
            <TextField label="Unit rate (IDR)" type="number" value={manRate} onChange={(e) => setManRate(e.target.value)} />
            <TextField label="Reason / note" value={manReason} onChange={(e) => setManReason(e.target.value)} />
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setManualOpen(false)}>Cancel</Button>
          <Button variant="contained" disabled={!manItemId || !manRate || createManual.isPending} onClick={() => createManual.mutate()}>
            Create draft
          </Button>
        </DialogActions>
      </Dialog>
    </Box>
  );
}
