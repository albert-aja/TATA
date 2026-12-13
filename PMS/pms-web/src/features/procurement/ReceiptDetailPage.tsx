import { useRef, useState } from "react";
import { Link as RouterLink, useParams } from "react-router-dom";
import { Alert, Box, Button, Chip, Link, Paper, Stack, Table, TableBody, TableCell, TableContainer, TableHead, TableRow, Typography } from "@mui/material";
import PageSkeleton from "../../components/PageSkeleton";
import { useAuthStore } from "../../store/authStore";
import { useReceipt, useReceiptAction, type ReceiptAction } from "./hooks";
import { apiMessage, httpStatus, qtyText, receiptStatusColor, titleCase } from "./statusColor";
import { qcReceiptColor } from "../qc/statusColor";

export default function ReceiptDetailPage() {
  const { id = "" } = useParams();
  const receipt = useReceipt(id);
  const act = useReceiptAction(id);
  const me = useAuthStore((s) => s.profile?.id);
  const canReceive = useAuthStore((s) => s.hasPermission("INV_RECEIVE"));
  const canViewStock = useAuthStore((s) => s.hasPermission("INV_VIEW"));
  const [error, setError] = useState<string | null>(null);
  // One key per post attempt: a retry after a lost response reuses it (the server then answers "duplicate"), a success starts a fresh one.
  const postKey = useRef(crypto.randomUUID());

  if (receipt.isLoading) return <PageSkeleton />;
  if (receipt.isError) {
    return (
      <Box>
        <Alert severity="warning">{httpStatus(receipt.error) === 404 ? "Goods receipt not found or you have no access to it." : "Could not load the goods receipt."}</Alert>
        <Link component={RouterLink} to="/procurement/receipts">Back to goods receipts</Link>
      </Box>
    );
  }
  const r = receipt.data!;
  const mine = canReceive && me === r.createdBy && r.status === "DRAFT";

  const run = async (action: ReceiptAction) => {
    setError(null);
    try {
      await act.mutateAsync(action);
      if (action.kind === "post") postKey.current = crypto.randomUUID();
    } catch (e) {
      setError(apiMessage(e, "The action failed"));
    }
  };

  return (
    <Box>
      <Link component={RouterLink} to="/procurement/receipts">← Goods receipts</Link>
      <Stack direction="row" sx={{ alignItems: "center", justifyContent: "space-between", mt: 1, mb: 1, flexWrap: "wrap", rowGap: 1 }}>
        <Stack direction="row" spacing={1} sx={{ alignItems: "center" }}>
          <Typography variant="h5">{r.no}</Typography>
          <Chip color={receiptStatusColor(r.status)} label={titleCase(r.status)} />
        </Stack>
        {mine && (
          <Stack direction="row" spacing={1}>
            <Button variant="contained" disabled={act.isPending} onClick={() => void run({ kind: "post", key: postKey.current })}>Post receipt</Button>
            <Button component={RouterLink} to={`/procurement/receipts/${r.id}/edit`} variant="outlined">Edit</Button>
            <Button color="error" disabled={act.isPending} onClick={() => void run({ kind: "cancel" })}>Cancel receipt</Button>
          </Stack>
        )}
      </Stack>
      <Typography color="text.secondary">
        Supplier: {r.supplierCode}
        {r.poId && r.poNo && <> · Purchase order <Link component={RouterLink} to={`/procurement/purchase-orders/${r.poId}`}>{r.poNo}</Link></>}
        {r.deliveryNoteNo ? ` · delivery note ${r.deliveryNoteNo}` : ""}
      </Typography>
      {r.postedAt && <Typography color="text.secondary">Stock booked {r.postedAt.slice(0, 10)}</Typography>}
      {r.status === "POSTED" && canViewStock && <Link component={RouterLink} to="/warehouse/ledger">Stock ledger</Link>}
      {error && <Alert severity="error" sx={{ my: 2 }}>{error}</Alert>}

      <TableContainer component={Paper} sx={{ mt: 2 }}>
        <Table size="small">
          <TableHead><TableRow><TableCell>#</TableCell><TableCell>Item</TableCell><TableCell>Lot</TableCell><TableCell>Expires</TableCell><TableCell>Serials</TableCell><TableCell>Class</TableCell><TableCell>QC</TableCell><TableCell align="right">Quantity</TableCell></TableRow></TableHead>
          <TableBody>
            {r.lines.map((l) => (
              <TableRow key={l.lineNo}>
                <TableCell>{l.lineNo}</TableCell>
                <TableCell>{l.itemCode}</TableCell>
                <TableCell>{l.lotNo ?? "–"}</TableCell>
                <TableCell>{l.expiresAt ? l.expiresAt.slice(0, 10) : "–"}</TableCell>
                <TableCell>{l.serials.length ? l.serials.join(", ") : "–"}</TableCell>
                <TableCell>{titleCase(l.inventoryClass)}</TableCell>
                <TableCell>
                  {l.qcStatus && l.qcStatus !== "NOT_REQUIRED"
                    ? <Chip size="small" color={qcReceiptColor(l.qcStatus)} label={titleCase(l.qcStatus)} />
                    : "–"}
                </TableCell>
                <TableCell align="right">{qtyText(l.qty)} {l.uom}</TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      </TableContainer>
    </Box>
  );
}
