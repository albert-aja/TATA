import { useRef, useState } from "react";
import { Alert, Button, Dialog, DialogActions, DialogContent, DialogTitle, Stack, Table, TableBody, TableCell, TableHead, TableRow, TextField, Typography } from "@mui/material";
import { usePrintLabel } from "./hooks";
import type { LabelPayload, Pallet } from "./types";
import { apiMessage, qtyText } from "./util";

export default function PalletLabelDialog({ open, onClose, pallet }: { open: boolean; onClose: () => void; pallet: Pallet }) {
  const print = usePrintLabel(pallet.id);
  const [copies, setCopies] = useState("1");
  const [label, setLabel] = useState<LabelPayload | null>(null);
  const [error, setError] = useState<string | null>(null);
  // Same key for a retry of the same attempt (a lost answer must not log a second print); a new key after success.
  const key = useRef(crypto.randomUUID());
  const n = Number(copies);
  const valid = Number.isInteger(n) && n >= 1 && n <= 20;

  const run = async () => {
    setError(null);
    try {
      setLabel(await print.mutateAsync({ copies: n, key: key.current }));
      key.current = crypto.randomUUID();
    } catch (e) {
      setError(apiMessage(e, "Could not print the label"));
    }
  };

  return (
    <Dialog open={open} onClose={onClose} fullWidth maxWidth="sm">
      <DialogTitle>Label for pallet {pallet.code}</DialogTitle>
      <DialogContent>
        <Stack spacing={2} sx={{ mt: 1 }}>
          {error && <Alert severity="error">{error}</Alert>}
          <TextField label="Copies" type="number" value={copies} onChange={(e) => setCopies(e.target.value)} error={!valid} helperText={valid ? undefined : "Between 1 and 20"} />
          {label && (
            <Stack spacing={1}>
              <Typography variant="h6" sx={{ fontFamily: "monospace" }}>{label.barcodeText}</Typography>
              <Typography color="text.secondary">{label.copies} copies requested</Typography>
              <Table size="small">
                <TableHead><TableRow><TableCell>Item</TableCell><TableCell>Lot</TableCell><TableCell align="right">Quantity</TableCell></TableRow></TableHead>
                <TableBody>
                  {label.lines.map((l, i) => (
                    <TableRow key={i}><TableCell>{l.itemCode} – {l.itemName}</TableCell><TableCell>{l.lotNo ?? "–"}</TableCell><TableCell align="right">{qtyText(l.qty)} {l.uom}</TableCell></TableRow>
                  ))}
                </TableBody>
              </Table>
            </Stack>
          )}
        </Stack>
      </DialogContent>
      <DialogActions>
        <Button onClick={onClose}>Close</Button>
        <Button variant="contained" disabled={!valid || print.isPending} onClick={() => void run()}>Print</Button>
      </DialogActions>
    </Dialog>
  );
}
