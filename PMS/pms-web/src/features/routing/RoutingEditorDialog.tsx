import { useState } from "react";
import {
  Alert, Button, Checkbox, Dialog, DialogActions, DialogContent, DialogTitle, FormControlLabel, IconButton, MenuItem, Stack, TextField, Typography,
} from "@mui/material";
import DeleteOutline from "@mui/icons-material/DeleteOutlined";
import { useItems } from "../items/hooks";
import { useCreateRouting, useUpdateRoutingVersion } from "./hooks";
import type { RoutingContentInput, RoutingVersion } from "./types";

interface OpDraft { seq: string; name: string; type: string; setup: string; run: string; qc: boolean }

const message = (e: unknown) => (e as { response?: { data?: { message?: string } } } | null)?.response?.data?.message ?? "Could not save the routing";

interface Props {
  open: boolean;
  onClose: () => void;
  /** Present when editing a draft; absent when creating a new routing. */
  version?: RoutingVersion;
  routingId?: string;
  onCreated?: (routingId: string) => void;
}

export default function RoutingEditorDialog({ open, onClose, version, routingId, onCreated }: Props) {
  const editing = version !== undefined && routingId !== undefined;
  const items = useItems({ status: "ACTIVE" });
  const create = useCreateRouting();
  const update = useUpdateRoutingVersion(routingId ?? "", version?.versionNo ?? 0);
  const manufactured = (items.data ?? []).filter((i) => i.kind === "FINISHED_GOOD" || i.kind === "SEMI_FINISHED");

  const [itemId, setItemId] = useState("");
  const [changeNote, setChangeNote] = useState(version?.changeNote ?? "");
  const [ops, setOps] = useState<OpDraft[]>(
    version
      ? version.operations.map((o) => ({ seq: String(o.seq), name: o.name, type: o.workstationType, setup: String(o.setupMin), run: String(o.runMinPerUnit), qc: o.qcRequired }))
      : [{ seq: "10", name: "", type: "", setup: "0", run: "0", qc: false }],
  );
  const [error, setError] = useState<string | null>(null);
  const [invalid, setInvalid] = useState(false);

  const setOp = (i: number, patch: Partial<OpDraft>) => setOps((os) => os.map((o, j) => (j === i ? { ...o, ...patch } : o)));
  const addOp = () => setOps((os) => [...os, { seq: String((Math.max(0, ...os.map((o) => Number(o.seq) || 0)) || 0) + 10), name: "", type: "", setup: "0", run: "0", qc: false }]);
  const opProblem = (o: OpDraft, i: number) =>
    !(Number(o.seq) > 0 && Number.isInteger(Number(o.seq))) || !o.name.trim() || !o.type.trim() || Number(o.setup) < 0 || Number(o.run) < 0 ||
    ops.findIndex((x) => Number(x.seq) === Number(o.seq)) !== i;
  const valid = (editing || !!itemId) && ops.length > 0 && ops.every((o, i) => !opProblem(o, i));

  const save = async () => {
    setError(null);
    if (!valid) {
      setInvalid(true);
      return;
    }
    const content: RoutingContentInput = {
      changeNote: changeNote.trim() || undefined, version: version?.version,
      operations: ops.map((o) => ({ seq: Number(o.seq), name: o.name.trim(), workstationType: o.type.trim(), setupMin: Number(o.setup) || 0, runMinPerUnit: Number(o.run) || 0, qcRequired: o.qc })),
    };
    try {
      if (editing) {
        await update.mutateAsync(content);
      } else {
        const created = await create.mutateAsync({ itemId, content });
        onCreated?.(created.routingId);
      }
      onClose();
    } catch (e) {
      setError(message(e));
    }
  };

  return (
    <Dialog open={open} onClose={onClose} fullWidth maxWidth="md">
      <DialogTitle>{editing ? `Edit draft – version ${version.versionNo}` : "New routing"}</DialogTitle>
      <DialogContent>
        <Stack spacing={2} sx={{ mt: 1 }}>
          {!editing && (
            <TextField select label="Product" value={itemId} onChange={(e) => setItemId(e.target.value)} error={invalid && !itemId}
              helperText={invalid && !itemId ? "Choose the finished or semi-finished item" : "Finished and semi-finished items only"}>
              {manufactured.map((i) => <MenuItem key={i.id} value={i.id}>{i.code} – {i.name}</MenuItem>)}
            </TextField>
          )}
          <TextField label="Change note" value={changeNote} onChange={(e) => setChangeNote(e.target.value)} />
          <Typography variant="subtitle2">Operations</Typography>
          {ops.map((o, i) => (
            <Stack key={i} direction={{ xs: "column", md: "row" }} spacing={1} sx={{ alignItems: "center" }}>
              <TextField size="small" label="Seq" type="number" value={o.seq} onChange={(e) => setOp(i, { seq: e.target.value })} sx={{ width: 90 }} />
              <TextField size="small" label="Operation" value={o.name} onChange={(e) => setOp(i, { name: e.target.value })} sx={{ minWidth: 200 }}
                error={invalid && opProblem(o, i)} helperText={invalid && opProblem(o, i) ? "Seq (unique), name and workstation type are required" : undefined} />
              <TextField size="small" label="Workstation type" value={o.type} onChange={(e) => setOp(i, { type: e.target.value })} sx={{ width: 180 }} />
              <TextField size="small" label="Setup min" type="number" value={o.setup} onChange={(e) => setOp(i, { setup: e.target.value })} sx={{ width: 110 }} />
              <TextField size="small" label="Run min/unit" type="number" value={o.run} onChange={(e) => setOp(i, { run: e.target.value })} sx={{ width: 120 }} />
              <FormControlLabel control={<Checkbox checked={o.qc} onChange={(e) => setOp(i, { qc: e.target.checked })} />} label="QC" />
              <IconButton aria-label={`Remove operation ${i + 1}`} disabled={ops.length === 1} onClick={() => setOps((os) => os.filter((_, j) => j !== i))}><DeleteOutline /></IconButton>
            </Stack>
          ))}
          <div><Button onClick={addOp}>Add operation</Button></div>
          {error && <Alert severity="error">{error}</Alert>}
        </Stack>
      </DialogContent>
      <DialogActions>
        <Button onClick={onClose}>Cancel</Button>
        <Button variant="contained" onClick={() => void save()}>{editing ? "Save draft" : "Create routing"}</Button>
      </DialogActions>
    </Dialog>
  );
}
