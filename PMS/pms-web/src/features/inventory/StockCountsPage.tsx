import { useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import {
  Alert, Box, Button, Chip, Dialog, DialogActions, DialogContent, DialogTitle,
  MenuItem, Paper, Stack, Table, TableBody, TableCell, TableContainer, TableHead,
  TableRow, TextField, Typography,
} from "@mui/material";
import { useAuthStore } from "../../store/authStore";
import { orgApi } from "../org/api";
import { inventoryApi } from "./api";
import type { StockCountDetail, StockCountStatus, StockCountType } from "./types";

const STATUSES: StockCountStatus[] = ["OPEN", "SUBMITTED", "POSTED", "REJECTED", "CANCELLED"];

export default function StockCountsPage() {
  const qc = useQueryClient();
  const canCount = useAuthStore((s) => s.hasPermission("INV_COUNT"));
  const canApprove = useAuthStore((s) => s.hasPermission("INV_COUNT_APPROVE"));
  const [statusFilter, setStatusFilter] = useState<StockCountStatus | "">("");
  const [openCreate, setOpenCreate] = useState(false);
  const [whId, setWhId] = useState("");
  const [countType, setCountType] = useState<StockCountType>("CYCLE");
  const [reason, setReason] = useState("");
  const [selectedId, setSelectedId] = useState<string | null>(null);
  const [qtyEdits, setQtyEdits] = useState<Record<number, string>>({});
  const [err, setErr] = useState<string | null>(null);

  const warehouses = useQuery({ queryKey: ["all-warehouses"], queryFn: orgApi.warehouses });
  const list = useQuery({
    queryKey: ["stock-counts", statusFilter],
    queryFn: () => inventoryApi.stockCounts({ status: statusFilter || undefined }),
  });
  const detail = useQuery({
    queryKey: ["stock-count", selectedId],
    queryFn: () => inventoryApi.stockCount(selectedId!),
    enabled: Boolean(selectedId),
  });

  const whCode = (id: string) => warehouses.data?.find((w) => w.id === id)?.code ?? id.slice(0, 8);

  const createMut = useMutation({
    mutationFn: () => inventoryApi.createStockCount({ warehouseId: whId, countType, reason: reason || undefined }),
    onSuccess: (created) => {
      setErr(null);
      setOpenCreate(false);
      setSelectedId(created.id);
      void qc.invalidateQueries({ queryKey: ["stock-counts"] });
    },
    onError: (e: unknown) => setErr(e instanceof Error ? e.message : "Failed to create stock count"),
  });

  const saveLinesMut = useMutation({
    mutationFn: (d: StockCountDetail) => inventoryApi.recordStockCountLines(
      d.id,
      d.lines.map((l) => ({
        lineNo: l.lineNo,
        itemId: l.itemId,
        binId: l.binId,
        lotId: l.lotId,
        inventoryClass: l.inventoryClass,
        countedQty: Number(qtyEdits[l.lineNo] ?? l.countedQty ?? l.systemQty),
      })),
    ),
    onSuccess: () => {
      setErr(null);
      void qc.invalidateQueries({ queryKey: ["stock-count", selectedId] });
    },
    onError: (e: unknown) => setErr(e instanceof Error ? e.message : "Failed to record counts"),
  });

  const submitMut = useMutation({
    mutationFn: (id: string) => inventoryApi.submitStockCount(id),
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["stock-counts"] });
      void qc.invalidateQueries({ queryKey: ["stock-count", selectedId] });
    },
    onError: (e: unknown) => setErr(e instanceof Error ? e.message : "Submit failed"),
  });

  const approveMut = useMutation({
    mutationFn: (id: string) => inventoryApi.approveStockCount(id),
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["stock-counts"] });
      void qc.invalidateQueries({ queryKey: ["stock-count", selectedId] });
    },
    onError: (e: unknown) => setErr(e instanceof Error ? e.message : "Approve failed"),
  });

  const rejectMut = useMutation({
    mutationFn: (id: string) => inventoryApi.rejectStockCount(id, "Rejected during review"),
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ["stock-counts"] });
      void qc.invalidateQueries({ queryKey: ["stock-count", selectedId] });
    },
  });

  return (
    <Box>
      <Stack direction="row" sx={{ alignItems: "center", justifyContent: "space-between", mb: 2 }}>
        <Typography variant="h5">Stock counts</Typography>
        {canCount && (
          <Button variant="contained" onClick={() => setOpenCreate(true)}>
            New stock count
          </Button>
        )}
      </Stack>

      {err && <Alert severity="error" sx={{ mb: 2 }}>{err}</Alert>}

      <Stack direction="row" spacing={2} sx={{ mb: 2 }}>
        <TextField
          select
          size="small"
          label="Status"
          value={statusFilter}
          sx={{ minWidth: 180 }}
          onChange={(e) => setStatusFilter(e.target.value as StockCountStatus | "")}
        >
          <MenuItem value="">All statuses</MenuItem>
          {STATUSES.map((s) => <MenuItem key={s} value={s}>{s}</MenuItem>)}
        </TextField>
      </Stack>

      <TableContainer component={Paper} sx={{ mb: 3 }}>
        <Table size="small">
          <TableHead>
            <TableRow>
              <TableCell>Number</TableCell>
              <TableCell>Warehouse</TableCell>
              <TableCell>Type</TableCell>
              <TableCell>Lines</TableCell>
              <TableCell>Status</TableCell>
              <TableCell align="right">Actions</TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {(list.data ?? []).map((c) => (
              <TableRow key={c.id} hover selected={c.id === selectedId}>
                <TableCell>{c.no}</TableCell>
                <TableCell>{whCode(c.warehouseId)}</TableCell>
                <TableCell>{c.countType}</TableCell>
                <TableCell>{c.lineCount}</TableCell>
                <TableCell>
                  <Chip
                    size="small"
                    color={c.status === "POSTED" ? "success" : c.status === "SUBMITTED" ? "info" : c.status === "REJECTED" ? "error" : "warning"}
                    label={c.status}
                  />
                </TableCell>
                <TableCell align="right">
                  <Stack direction="row" spacing={1} sx={{ justifyContent: "flex-end" }}>
                    <Button size="small" onClick={() => { setSelectedId(c.id); setQtyEdits({}); }}>
                      Inspect
                    </Button>
                    {canApprove && c.status === "SUBMITTED" && (
                      <>
                        <Button size="small" variant="contained" onClick={() => approveMut.mutate(c.id)}>
                          Approve
                        </Button>
                        <Button size="small" color="error" onClick={() => rejectMut.mutate(c.id)}>
                          Reject
                        </Button>
                      </>
                    )}
                  </Stack>
                </TableCell>
              </TableRow>
            ))}
            {list.data?.length === 0 && (
              <TableRow>
                <TableCell colSpan={6}>No stock counts to show.</TableCell>
              </TableRow>
            )}
          </TableBody>
        </Table>
      </TableContainer>

      {detail.data && (
        <Paper sx={{ p: 2 }}>
          <Stack direction="row" sx={{ alignItems: "center", justifyContent: "space-between", mb: 1.5 }}>
            <Typography variant="h6">
              {detail.data.no} ({detail.data.status})
            </Typography>
            {canCount && detail.data.status === "OPEN" && (
              <Stack direction="row" spacing={1}>
                <Button size="small" variant="outlined" onClick={() => saveLinesMut.mutate(detail.data!)}>
                  Save counts
                </Button>
                <Button size="small" variant="contained" onClick={() => submitMut.mutate(detail.data!.id)}>
                  Submit
                </Button>
              </Stack>
            )}
          </Stack>
          <Table size="small">
            <TableHead>
              <TableRow>
                <TableCell>#</TableCell>
                <TableCell>Item</TableCell>
                <TableCell>Lot</TableCell>
                <TableCell align="right">System</TableCell>
                <TableCell align="right">Counted</TableCell>
                <TableCell align="right">Variance</TableCell>
              </TableRow>
            </TableHead>
            <TableBody>
              {detail.data.lines.map((l) => (
                <TableRow key={l.lineNo}>
                  <TableCell>{l.lineNo}</TableCell>
                  <TableCell>{l.itemCode}</TableCell>
                  <TableCell>{l.lotNo ?? "-"}</TableCell>
                  <TableCell align="right">{l.systemQty} {l.uom}</TableCell>
                  <TableCell align="right">
                    {canCount && detail.data?.status === "OPEN" ? (
                      <TextField
                        size="small"
                        type="number"
                        sx={{ width: 100 }}
                        value={qtyEdits[l.lineNo] ?? (l.countedQty ?? "")}
                        onChange={(e) => setQtyEdits({ ...qtyEdits, [l.lineNo]: e.target.value })}
                      />
                    ) : (
                      l.countedQty ?? "-"
                    )}
                  </TableCell>
                  <TableCell align="right">{l.varianceQty ?? "-"}</TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        </Paper>
      )}

      <Dialog open={openCreate} onClose={() => setOpenCreate(false)} maxWidth="sm" fullWidth>
        <DialogTitle>New stock count</DialogTitle>
        <DialogContent sx={{ display: "flex", flexDirection: "column", gap: 2, pt: 1 }}>
          <TextField select label="Warehouse" value={whId} onChange={(e) => setWhId(e.target.value)} size="small">
            {(warehouses.data ?? []).map((w) => <MenuItem key={w.id} value={w.id}>{w.code} – {w.name}</MenuItem>)}
          </TextField>
          <TextField select label="Count type" value={countType} onChange={(e) => setCountType(e.target.value as StockCountType)} size="small">
            <MenuItem value="CYCLE">CYCLE</MenuItem>
            <MenuItem value="FULL">FULL</MenuItem>
            <MenuItem value="SPOT">SPOT</MenuItem>
          </TextField>
          <TextField label="Reason" value={reason} onChange={(e) => setReason(e.target.value)} size="small" />
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setOpenCreate(false)}>Close</Button>
          <Button variant="contained" disabled={!whId || createMut.isPending} onClick={() => createMut.mutate()}>
            Create
          </Button>
        </DialogActions>
      </Dialog>
    </Box>
  );
}
