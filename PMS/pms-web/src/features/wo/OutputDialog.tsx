import { useRef, useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { Alert, Button, Dialog, DialogActions, DialogContent, DialogTitle, MenuItem, Stack, TextField } from "@mui/material";
import { orgApi } from "../org/api";
import { useExecute } from "./hooks";
import type { WorkOrder } from "./types";

const message = (e: unknown) => (e as { response?: { data?: { message?: string } } } | null)?.response?.data?.message ?? "The request failed";

/** Records finished goods into stock. The Idempotency-Key lives as long as the dialog (reset after a success). */
export default function OutputDialog({ open, onClose, workOrder }: { open: boolean; onClose: () => void; workOrder: WorkOrder }) {
  const exec = useExecute(workOrder.id);
  const key = useRef<string>(crypto.randomUUID());
  const warehouses = useQuery({ queryKey: ["factory-warehouses", workOrder.factoryId], queryFn: () => orgApi.warehousesOfFactory(workOrder.factoryId) });
  const [warehouseId, setWarehouseId] = useState(workOrder.outputWarehouseId ?? "");
  const [qty, setQty] = useState("");
  const [lotNo, setLotNo] = useState("");
  const [binId, setBinId] = useState("");
  const [serialsText, setSerialsText] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [invalid, setInvalid] = useState(false);
  const bins = useQuery({ queryKey: ["bins", warehouseId], queryFn: () => orgApi.bins(warehouseId), enabled: warehouseId !== "" });
  const valid = warehouseId !== "" && Number(qty) > 0;

  const submit = async () => {
    setError(null);
    if (!valid) {
      setInvalid(true);
      return;
    }
    const serials = serialsText
      .split(/[,\n]/)
      .map((s) => s.trim())
      .filter((s) => s.length > 0);
    try {
      await exec.mutateAsync({
        kind: "outputs",
        key: key.current,
        body: {
          warehouseId,
          qty: Number(qty),
          lotNo: lotNo.trim() || undefined,
          binId: binId || undefined,
          serials: serials.length > 0 ? serials : undefined,
        },
      });
      key.current = crypto.randomUUID();
      onClose();
    } catch (e) {
      setError(message(e));
    }
  };

  return (
    <Dialog open={open} onClose={onClose} fullWidth maxWidth="sm">
      <DialogTitle>Record output – {workOrder.itemCode}</DialogTitle>
      <DialogContent>
        <Stack spacing={2} sx={{ mt: 1 }}>
          <TextField select label="Warehouse" value={warehouseId} onChange={(e) => { setWarehouseId(e.target.value); setBinId(""); }} error={invalid && !warehouseId}
            helperText={invalid && !warehouseId ? "Choose where the finished goods go" : undefined}>
            {(warehouses.data ?? []).map((w) => <MenuItem key={w.id} value={w.id}>{w.code} – {w.name}</MenuItem>)}
          </TextField>
          <TextField select label="Bin (optional)" value={binId} onChange={(e) => setBinId(e.target.value)} disabled={!warehouseId}>
            <MenuItem value="">No bin</MenuItem>
            {(bins.data ?? []).map((b) => <MenuItem key={b.id} value={b.id}>{b.code}</MenuItem>)}
          </TextField>
          <Stack direction="row" spacing={2}>
            <TextField label="Quantity" type="number" value={qty} onChange={(e) => setQty(e.target.value)} error={invalid && !(Number(qty) > 0)}
              helperText={invalid && !(Number(qty) > 0) ? "Must be above zero" : `Planned ${Number(workOrder.plannedQty)} ${workOrder.uom}, done ${Number(workOrder.completedBaseQty)}`} />
            <TextField label="Lot number" value={lotNo} onChange={(e) => setLotNo(e.target.value)} helperText="Required for lot-tracked products" />
          </Stack>
          <TextField label="Serial numbers (optional)" multiline minRows={2} value={serialsText} onChange={(e) => setSerialsText(e.target.value)}
            helperText="Comma or newline separated; leave blank to auto-generate per item serial policy" />
          {error && <Alert severity="error">{error}</Alert>}
        </Stack>
      </DialogContent>
      <DialogActions>
        <Button onClick={onClose}>Cancel</Button>
        <Button variant="contained" onClick={() => void submit()}>Record output</Button>
      </DialogActions>
    </Dialog>
  );
}
