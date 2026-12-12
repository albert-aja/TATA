import { useRef, useState } from "react";
import { Alert, Button, Dialog, DialogActions, DialogContent, DialogTitle, MenuItem, Stack, TextField } from "@mui/material";
import { useRecordDefect } from "./hooks";
import type { DefectSeverity, WorkOrder } from "./types";

const message = (e: unknown) => (e as { response?: { data?: { message?: string } } } | null)?.response?.data?.message ?? "The request failed";

/** Records a production defect. The Idempotency-Key lives as long as the dialog (reset after success). */
export default function DefectDialog({ open, onClose, workOrder }: { open: boolean; onClose: () => void; workOrder: WorkOrder }) {
  const record = useRecordDefect(workOrder.id);
  const key = useRef<string>(crypto.randomUUID());
  const [defectCode, setDefectCode] = useState("");
  const [severity, setSeverity] = useState<DefectSeverity>("MINOR");
  const [qty, setQty] = useState("");
  const [lotNo, setLotNo] = useState("");
  const [note, setNote] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [invalid, setInvalid] = useState(false);

  const valid = defectCode.trim().length > 0 && Number(qty) > 0;

  const submit = async () => {
    setError(null);
    if (!valid) {
      setInvalid(true);
      return;
    }
    try {
      await record.mutateAsync({
        key: key.current,
        body: {
          defectCode: defectCode.trim(),
          severity,
          qty: Number(qty),
          lotNo: lotNo.trim() || undefined,
          note: note.trim() || undefined,
        },
      });
      key.current = crypto.randomUUID();
      onClose();
    } catch (e) {
      setError(message(e));
    }
  };

  return (
    <Dialog open={open} onClose={onClose} fullWidth maxWidth="xs">
      <DialogTitle>Record defect – {workOrder.itemCode}</DialogTitle>
      <DialogContent>
        <Stack spacing={2} sx={{ mt: 1 }}>
          <TextField label="Defect code" value={defectCode} onChange={(e) => setDefectCode(e.target.value)} error={invalid && !defectCode.trim()}
            helperText={invalid && !defectCode.trim() ? "Required" : undefined} />
          <Stack direction="row" spacing={2}>
            <TextField select label="Severity" value={severity} onChange={(e) => setSeverity(e.target.value as DefectSeverity)} sx={{ minWidth: 140 }}>
              <MenuItem value="MINOR">Minor</MenuItem>
              <MenuItem value="MAJOR">Major</MenuItem>
              <MenuItem value="CRITICAL">Critical</MenuItem>
            </TextField>
            <TextField label="Quantity" type="number" value={qty} onChange={(e) => setQty(e.target.value)} error={invalid && !(Number(qty) > 0)}
              helperText={invalid && !(Number(qty) > 0) ? "Must be above zero" : workOrder.uom} />
          </Stack>
          <TextField label="Lot number (optional)" value={lotNo} onChange={(e) => setLotNo(e.target.value)} />
          <TextField label="Note (optional)" multiline minRows={2} value={note} onChange={(e) => setNote(e.target.value)} />
          {error && <Alert severity="error">{error}</Alert>}
        </Stack>
      </DialogContent>
      <DialogActions>
        <Button onClick={onClose}>Cancel</Button>
        <Button variant="contained" onClick={() => void submit()}>Save defect</Button>
      </DialogActions>
    </Dialog>
  );
}
