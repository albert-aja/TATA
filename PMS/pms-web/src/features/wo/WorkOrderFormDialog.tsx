import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { Alert, Button, Dialog, DialogActions, DialogContent, DialogTitle, MenuItem, Stack, TextField } from "@mui/material";
import { useItems, useUoms } from "../items/hooks";
import { orgApi } from "../org/api";
import { useCreateWorkOrder, useUpdateWorkOrder } from "./hooks";
import type { WorkOrder, WorkOrderInput } from "./types";

const message = (e: unknown) => (e as { response?: { data?: { message?: string } } } | null)?.response?.data?.message ?? "Could not save the work order";

interface Props {
  open: boolean;
  onClose: () => void;
  /** Present when editing a draft. */
  workOrder?: WorkOrder;
  onCreated?: (id: string) => void;
}

export default function WorkOrderFormDialog({ open, onClose, workOrder, onCreated }: Props) {
  const editing = workOrder !== undefined;
  const factories = useQuery({ queryKey: ["factories"], queryFn: orgApi.factories });
  const items = useItems({ status: "ACTIVE" });
  const uoms = useUoms();
  const create = useCreateWorkOrder();
  const update = useUpdateWorkOrder(workOrder?.id ?? "");

  const [factoryId, setFactoryId] = useState(workOrder?.factoryId ?? "");
  const [itemId, setItemId] = useState(workOrder?.itemId ?? "");
  const [qty, setQty] = useState(workOrder ? String(workOrder.plannedQty) : "");
  const [uom, setUom] = useState(workOrder?.uom ?? "");
  const [start, setStart] = useState(workOrder?.plannedStart ?? "");
  const [end, setEnd] = useState(workOrder?.plannedEnd ?? "");
  const [priority, setPriority] = useState(String(workOrder?.priority ?? 5));
  const [warehouseId, setWarehouseId] = useState(workOrder?.outputWarehouseId ?? "");
  const [error, setError] = useState<string | null>(null);
  const [invalid, setInvalid] = useState(false);

  const warehouses = useQuery({ queryKey: ["factory-warehouses", factoryId], queryFn: () => orgApi.warehousesOfFactory(factoryId), enabled: factoryId !== "" });
  const manufactured = (items.data ?? []).filter((i) => i.kind === "FINISHED_GOOD" || i.kind === "SEMI_FINISHED");
  const dateProblem = start !== "" && end !== "" && end < start;
  const valid = factoryId !== "" && itemId !== "" && Number(qty) > 0 && uom !== "" && !dateProblem && Number(priority) >= 1 && Number(priority) <= 9;

  const pickItem = (id: string) => {
    setItemId(id);
    if (!uom) setUom(manufactured.find((i) => i.id === id)?.baseUom ?? "");
  };

  const save = async () => {
    setError(null);
    if (!valid) {
      setInvalid(true);
      return;
    }
    const input: WorkOrderInput = {
      factoryId, itemId, plannedQty: Number(qty), uom, plannedStart: start || undefined, plannedEnd: end || undefined,
      priority: Number(priority), outputWarehouseId: warehouseId || undefined, version: workOrder?.version,
    };
    try {
      if (editing) {
        await update.mutateAsync(input);
      } else {
        const created = await create.mutateAsync(input);
        onCreated?.(created.id);
      }
      onClose();
    } catch (e) {
      setError(message(e));
    }
  };

  return (
    <Dialog open={open} onClose={onClose} fullWidth maxWidth="sm">
      <DialogTitle>{editing ? `Edit ${workOrder.no}` : "New work order"}</DialogTitle>
      <DialogContent>
        <Stack spacing={2} sx={{ mt: 1 }}>
          <TextField select label="Factory" value={factoryId} disabled={editing} onChange={(e) => { setFactoryId(e.target.value); setWarehouseId(""); }}
            error={invalid && !factoryId} helperText={invalid && !factoryId ? "Choose a factory" : undefined}>
            {(factories.data ?? []).map((f) => <MenuItem key={f.id} value={f.id}>{f.code} – {f.name}</MenuItem>)}
          </TextField>
          <TextField select label="Product" value={itemId} onChange={(e) => pickItem(e.target.value)} error={invalid && !itemId}
            helperText={invalid && !itemId ? "Choose the product to build" : "Finished and semi-finished items only"}>
            {manufactured.map((i) => <MenuItem key={i.id} value={i.id}>{i.code} – {i.name}</MenuItem>)}
          </TextField>
          <Stack direction="row" spacing={2}>
            <TextField label="Planned quantity" type="number" value={qty} onChange={(e) => setQty(e.target.value)} error={invalid && !(Number(qty) > 0)}
              helperText={invalid && !(Number(qty) > 0) ? "Must be above zero" : undefined} />
            <TextField select label="Unit" value={uom} onChange={(e) => setUom(e.target.value)} sx={{ minWidth: 120 }} error={invalid && !uom}>
              {(uoms.data ?? []).map((u) => <MenuItem key={u.code} value={u.code}>{u.code}</MenuItem>)}
            </TextField>
            <TextField label="Priority (1-9)" type="number" value={priority} onChange={(e) => setPriority(e.target.value)} sx={{ width: 130 }} />
          </Stack>
          <Stack direction="row" spacing={2}>
            <TextField label="Planned start" type="date" value={start} onChange={(e) => setStart(e.target.value)} slotProps={{ inputLabel: { shrink: true } }} />
            <TextField label="Planned end" type="date" value={end} onChange={(e) => setEnd(e.target.value)} slotProps={{ inputLabel: { shrink: true } }}
              error={dateProblem} helperText={dateProblem ? "End cannot be before start" : undefined} />
          </Stack>
          <TextField select label="Output warehouse (optional)" value={warehouseId} onChange={(e) => setWarehouseId(e.target.value)} disabled={!factoryId}>
            <MenuItem value="">None</MenuItem>
            {(warehouses.data ?? []).map((w) => <MenuItem key={w.id} value={w.id}>{w.code} – {w.name}</MenuItem>)}
          </TextField>
          {error && <Alert severity="error">{error}</Alert>}
        </Stack>
      </DialogContent>
      <DialogActions>
        <Button onClick={onClose}>Cancel</Button>
        <Button variant="contained" onClick={() => void save()}>{editing ? "Save" : "Create work order"}</Button>
      </DialogActions>
    </Dialog>
  );
}
