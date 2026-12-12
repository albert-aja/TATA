import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { Link as RouterLink, useParams } from "react-router-dom";
import { Alert, Box, Button, Chip, Link, Paper, Stack, Table, TableBody, TableCell, TableContainer, TableHead, TableRow, Typography } from "@mui/material";
import PageSkeleton from "../../components/PageSkeleton";
import { useAuthStore } from "../../store/authStore";
import { orgApi } from "../org/api";
import PalletContentsDialog from "./PalletContentsDialog";
import PalletLabelDialog from "./PalletLabelDialog";
import { usePallet, usePalletAction } from "./hooks";
import { apiMessage, httpStatus, palletColor, qtyText, titleCase } from "./util";

export default function PalletDetailPage() {
  const { id = "" } = useParams();
  const pallet = usePallet(id);
  const act = usePalletAction(id);
  const canManage = useAuthStore((s) => s.hasPermission("INV_PALLET"));
  const canPutaway = useAuthStore((s) => s.hasPermission("INV_PUTAWAY"));
  const warehouses = useQuery({ queryKey: ["all-warehouses"], queryFn: orgApi.warehouses });
  const [error, setError] = useState<string | null>(null);
  const [editOpen, setEditOpen] = useState(false);
  const [labelOpen, setLabelOpen] = useState(false);
  const warehouseId = pallet.data?.warehouseId;
  const bins = useQuery({ queryKey: ["bins", warehouseId], queryFn: () => orgApi.bins(warehouseId!), enabled: !!warehouseId });

  if (pallet.isLoading) return <PageSkeleton />;
  if (pallet.isError) {
    return (
      <Box>
        <Alert severity="warning">{httpStatus(pallet.error) === 404 ? "Pallet not found or you have no access to it." : "Could not load the pallet."}</Alert>
        <Link component={RouterLink} to="/warehouse/pallets">Back to pallets</Link>
      </Box>
    );
  }
  const p = pallet.data!;
  const wh = warehouses.data?.find((w) => w.id === p.warehouseId)?.code ?? p.warehouseId.slice(0, 8);
  const bin = p.binId ? bins.data?.find((b) => b.id === p.binId)?.code ?? p.binId.slice(0, 8) : "no bin";

  const run = async (kind: "close" | "reopen") => {
    setError(null);
    try {
      await act.mutateAsync(kind);
    } catch (e) {
      setError(apiMessage(e, "The action failed"));
    }
  };

  return (
    <Box>
      <Link component={RouterLink} to="/warehouse/pallets">← Pallets</Link>
      <Stack direction="row" sx={{ alignItems: "center", justifyContent: "space-between", mt: 1, mb: 1, flexWrap: "wrap", rowGap: 1 }}>
        <Stack direction="row" spacing={1} sx={{ alignItems: "center" }}>
          <Typography variant="h5" sx={{ fontFamily: "monospace" }}>{p.code}</Typography>
          <Chip color={palletColor(p.status)} label={titleCase(p.status)} />
        </Stack>
        <Stack direction="row" spacing={1}>
          {canManage && p.status === "OPEN" && <Button variant="contained" onClick={() => setEditOpen(true)}>Edit contents</Button>}
          {canManage && <Button onClick={() => setLabelOpen(true)}>Print label</Button>}
          {canManage && p.status === "OPEN" && <Button onClick={() => void run("close")} disabled={act.isPending}>Close pallet</Button>}
          {canManage && p.status === "CLOSED" && <Button onClick={() => void run("reopen")} disabled={act.isPending}>Reopen pallet</Button>}
          {canPutaway && p.contents.length > 0 && <Button component={RouterLink} to={`/warehouse/putaway/new?palletId=${p.id}`} variant="outlined">Put away</Button>}
        </Stack>
      </Stack>
      <Typography color="text.secondary">Warehouse {wh} · bin {bin}</Typography>
      {!p.consistent && <Alert severity="warning" sx={{ my: 2 }}>The contents of this pallet no longer matches the stock at its location (stock was withdrawn or moved). Fix the contents before putting it away.</Alert>}
      {error && <Alert severity="error" sx={{ my: 2 }}>{error}</Alert>}

      <TableContainer component={Paper} sx={{ mt: 2 }}>
        <Table size="small">
          <TableHead><TableRow><TableCell>Item</TableCell><TableCell>Lot</TableCell><TableCell>Serials</TableCell><TableCell>Class</TableCell><TableCell align="right">Quantity</TableCell></TableRow></TableHead>
          <TableBody>
            {p.contents.map((c, i) => (
              <TableRow key={i}>
                <TableCell>{c.itemCode}</TableCell>
                <TableCell>{c.lotNo ?? "–"}</TableCell>
                <TableCell>{c.serials.length ? c.serials.join(", ") : "–"}</TableCell>
                <TableCell>{titleCase(c.inventoryClass)}</TableCell>
                <TableCell align="right">{qtyText(c.qty)} {c.uom}</TableCell>
              </TableRow>
            ))}
            {p.contents.length === 0 && <TableRow><TableCell colSpan={5}>This pallet is empty.</TableCell></TableRow>}
          </TableBody>
        </Table>
      </TableContainer>
      {canManage && editOpen && <PalletContentsDialog open onClose={() => setEditOpen(false)} pallet={p} />}
      {canManage && labelOpen && <PalletLabelDialog open onClose={() => setLabelOpen(false)} pallet={p} />}
    </Box>
  );
}
