import { useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Link as RouterLink, useNavigate } from "react-router-dom";
import {
  Alert, Box, Button, Chip, Dialog, DialogActions, DialogContent, DialogTitle,
  Link, MenuItem, Paper, Stack, Table, TableBody, TableCell, TableContainer,
  TableHead, TableRow, TextField, Typography,
} from "@mui/material";
import { useAuthStore } from "../../store/authStore";
import { orgApi } from "../org/api";
import { woApi } from "../wo/api";
import { costApi } from "./api";
import { useProductionCosts } from "./hooks";
import type { ProductionCostStatus } from "./types";

const errMsg = (e: unknown) =>
  (e as { response?: { data?: { message?: string } } } | null)?.response?.data?.message ?? "Computation failed";

export default function ProductionCostListPage() {
  const canCompute = useAuthStore((s) => s.hasPermission("COST_STD_PREPARE") || s.hasPermission("COST_ACTUAL_FINALIZE"));
  const navigate = useNavigate();
  const qc = useQueryClient();

  const [factoryId, setFactoryId] = useState("");
  const [statusFilter, setStatusFilter] = useState<ProductionCostStatus | "">("");
  const [error, setError] = useState<string | null>(null);
  const [computeOpen, setComputeOpen] = useState(false);
  const [woId, setWoId] = useState("");
  const [pricesText, setPricesText] = useState("");

  const factories = useQuery({ queryKey: ["factories"], queryFn: orgApi.factories });
  const wos = useQuery({
    queryKey: ["wo-for-cost", factoryId],
    queryFn: () => woApi.list({ factoryId: factoryId || undefined }),
    enabled: computeOpen,
  });
  const list = useProductionCosts({
    factoryId: factoryId || undefined,
    status: statusFilter || undefined,
  });

  const compute = useMutation({
    mutationFn: () => {
      const materialUnitPrices: Record<string, number> = {};
      for (const rawLine of pricesText.split("\n")) {
        const line = rawLine.trim();
        if (!line) continue;
        const [itemId, priceStr] = line.split(/[=:,]/).map((s) => s.trim());
        if (itemId && priceStr && !Number.isNaN(Number(priceStr))) {
          materialUnitPrices[itemId] = Number(priceStr);
        }
      }
      return costApi.computeProductionCost({ woId, materialUnitPrices });
    },
    onSuccess: (detail) => {
      setComputeOpen(false);
      setError(null);
      void qc.invalidateQueries({ queryKey: ["production-costs"] });
      navigate(`/costing/production/${detail.id}`);
    },
    onError: (e) => setError(errMsg(e)),
  });

  const factoryName = (fid: string) => factories.data?.find((f) => f.id === fid)?.name ?? fid;

  return (
    <Box>
      <Stack direction="row" sx={{ alignItems: "center", justifyContent: "space-between", mb: 2 }}>
        <Typography variant="h5">Actual Production Costs</Typography>
        {canCompute && (
          <Button variant="contained" onClick={() => setComputeOpen(true)}>Compute WO cost</Button>
        )}
      </Stack>

      {error && <Alert severity="error" sx={{ mb: 2 }}>{error}</Alert>}

      <Stack direction="row" spacing={2} sx={{ mb: 2 }}>
        <TextField select size="small" label="Factory" value={factoryId} onChange={(e) => setFactoryId(e.target.value)} sx={{ minWidth: 200 }}>
          <MenuItem value="">All factories</MenuItem>
          {(factories.data ?? []).map((f) => <MenuItem key={f.id} value={f.id}>{f.code} – {f.name}</MenuItem>)}
        </TextField>
        <TextField select size="small" label="Status" value={statusFilter} onChange={(e) => setStatusFilter(e.target.value as ProductionCostStatus | "")} sx={{ minWidth: 170 }}>
          <MenuItem value="">All statuses</MenuItem>
          <MenuItem value="PROVISIONAL">PROVISIONAL</MenuItem>
          <MenuItem value="FINAL">FINAL</MenuItem>
          <MenuItem value="SUPERSEDED">SUPERSEDED</MenuItem>
        </TextField>
      </Stack>

      <TableContainer component={Paper}>
        <Table size="small">
          <TableHead>
            <TableRow>
              <TableCell>Work order</TableCell>
              <TableCell>Item</TableCell>
              <TableCell>Factory</TableCell>
              <TableCell>Scope</TableCell>
              <TableCell>Ver</TableCell>
              <TableCell align="right">Qty good</TableCell>
              <TableCell align="right">Total amount</TableCell>
              <TableCell align="right">Unit cost</TableCell>
              <TableCell>Status</TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {(list.data ?? []).map((p) => (
              <TableRow key={p.id} hover>
                <TableCell>
                  <Link component={RouterLink} to={`/costing/production/${p.id}`}>{p.woNo}</Link>
                </TableCell>
                <TableCell>{p.itemCode ?? p.itemId} — {p.itemName ?? ""}</TableCell>
                <TableCell>{factoryName(p.factoryId)}</TableCell>
                <TableCell>{p.scope}</TableCell>
                <TableCell>v{p.costVersion}</TableCell>
                <TableCell align="right">{p.qtyGood} {p.baseUom}</TableCell>
                <TableCell align="right">{p.totalAmount.toLocaleString()} {p.currency}</TableCell>
                <TableCell align="right">{p.costPerBaseUom.toLocaleString()}</TableCell>
                <TableCell>
                  <Chip size="small" label={p.status}
                    color={p.status === "FINAL" ? "success" : p.status === "PROVISIONAL" ? "warning" : "secondary"} />
                </TableCell>
              </TableRow>
            ))}
            {list.data?.length === 0 && (
              <TableRow><TableCell colSpan={9}>No production costs computed yet.</TableCell></TableRow>
            )}
          </TableBody>
        </Table>
      </TableContainer>

      <Dialog open={computeOpen} onClose={() => setComputeOpen(false)} fullWidth maxWidth="sm">
        <DialogTitle>Compute work order cost</DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ mt: 1 }}>
            <TextField select label="Work order" value={woId} onChange={(e) => setWoId(e.target.value)}>
              {(wos.data ?? []).map((w) => (
                <MenuItem key={w.id} value={w.id}>{w.no} — {w.itemCode} ({w.status})</MenuItem>
              ))}
            </TextField>
            <TextField multiline minRows={3} label="Component price overrides (optional, itemId=unitPrice per line)"
              value={pricesText} onChange={(e) => setPricesText(e.target.value)} />
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setComputeOpen(false)}>Cancel</Button>
          <Button variant="contained" disabled={!woId || compute.isPending} onClick={() => compute.mutate()}>
            Compute provisional cost
          </Button>
        </DialogActions>
      </Dialog>
    </Box>
  );
}
