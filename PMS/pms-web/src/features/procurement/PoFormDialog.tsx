import { useState } from "react";
import { zodResolver } from "@hookform/resolvers/zod";
import { useQuery } from "@tanstack/react-query";
import { Alert, Box, Button, Dialog, DialogActions, DialogContent, DialogTitle, IconButton, MenuItem, Stack, TextField, Typography } from "@mui/material";
import DeleteIcon from "@mui/icons-material/Delete";
import { Controller, useFieldArray, useForm } from "react-hook-form";
import { z } from "zod";
import { itemsApi } from "../items/api";
import { orgApi } from "../org/api";
import { useCreatePo, useSuppliers, useUpdatePo } from "./hooks";
import { apiMessage } from "./statusColor";
import type { PoInput, PurchaseOrder } from "./types";

const lineSchema = z.object({
  itemId: z.string().min(1, "Select an item"),
  qty: z.string().refine((v) => v.trim() !== "" && Number(v) > 0, "Quantity must be greater than zero"),
  uom: z.string().min(1, "Select a unit"),
});
const schema = z.object({
  factoryId: z.string().min(1, "Select a factory"),
  supplierId: z.string().min(1, "Select a supplier"),
  expectedDate: z.string(),
  currency: z.string().refine((v) => v === "" || /^[A-Za-z]{3}$/.test(v), "Currency must be three letters"),
  note: z.string().max(300, "At most 300 characters"),
  lines: z.array(lineSchema).min(1, "Add at least one line"),
});
type Values = z.infer<typeof schema>;
const emptyLine = { itemId: "", qty: "", uom: "" };

export default function PoFormDialog({ open, onClose, po }: { open: boolean; onClose: () => void; po?: PurchaseOrder }) {
  const editing = !!po;
  const factories = useQuery({ queryKey: ["factories"], queryFn: orgApi.factories, enabled: open });
  const suppliers = useSuppliers(true);
  const itemsQuery = useQuery({ queryKey: ["items", {}], queryFn: () => itemsApi.list({}), enabled: open });
  const uoms = useQuery({ queryKey: ["uoms"], queryFn: itemsApi.uoms, enabled: open });
  const create = useCreatePo();
  const update = useUpdatePo(po?.id ?? "");
  const [serverError, setServerError] = useState<string | null>(null);
  const items = itemsQuery.data ?? [];

  const { control, register, handleSubmit, setValue, formState: { errors } } = useForm<Values>({
    resolver: zodResolver(schema),
    defaultValues: po
      ? { factoryId: po.factoryId, supplierId: po.supplierId, expectedDate: po.expectedDate ?? "", currency: po.currency ?? "", note: po.note ?? "",
          lines: po.lines.map((l) => ({ itemId: l.itemId, qty: String(l.qty), uom: l.uom })) }
      : { factoryId: "", supplierId: "", expectedDate: "", currency: "", note: "", lines: [{ ...emptyLine }] },
  });
  const { fields, append, remove } = useFieldArray({ control, name: "lines" });

  const submit = handleSubmit(async (v) => {
    setServerError(null);
    const payload: PoInput = {
      factoryId: v.factoryId, supplierId: v.supplierId, expectedDate: v.expectedDate || null, currency: v.currency ? v.currency.toUpperCase() : null, note: v.note.trim() || null,
      lines: v.lines.map((l) => ({ itemId: l.itemId, qty: Number(l.qty), uom: l.uom })),
    };
    try {
      if (po) await update.mutateAsync(payload);
      else await create.mutateAsync(payload);
      onClose();
    } catch (e) {
      setServerError(apiMessage(e, "Could not save the purchase order"));
    }
  });

  return (
    <Dialog open={open} onClose={onClose} fullWidth maxWidth="md">
      <form onSubmit={submit} noValidate>
        <DialogTitle>{editing ? `Edit ${po.no}` : "New purchase order"}</DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ mt: 1 }}>
            {serverError && <Alert severity="error">{serverError}</Alert>}
            <Stack direction={{ xs: "column", sm: "row" }} spacing={2}>
              <Controller name="factoryId" control={control} render={({ field }) => (
                <TextField select label="Factory" {...field} fullWidth disabled={editing} error={!!errors.factoryId} helperText={errors.factoryId?.message}>
                  {(factories.data ?? []).map((f) => <MenuItem key={f.id} value={f.id}>{f.code} – {f.name}</MenuItem>)}
                </TextField>
              )} />
              <Controller name="supplierId" control={control} render={({ field }) => (
                <TextField select label="Supplier" {...field} fullWidth error={!!errors.supplierId} helperText={errors.supplierId?.message}>
                  {(suppliers.data ?? []).map((s) => <MenuItem key={s.id} value={s.id}>{s.code} – {s.name}</MenuItem>)}
                </TextField>
              )} />
            </Stack>
            <Stack direction={{ xs: "column", sm: "row" }} spacing={2}>
              <TextField label="Expected date" type="date" {...register("expectedDate")} slotProps={{ inputLabel: { shrink: true } }} />
              <TextField label="Currency" {...register("currency")} error={!!errors.currency} helperText={errors.currency?.message} sx={{ maxWidth: 140 }} />
              <TextField label="Note" {...register("note")} fullWidth error={!!errors.note} helperText={errors.note?.message} />
            </Stack>
            <Typography variant="subtitle1">Lines</Typography>
            {fields.map((f, i) => (
              <Box key={f.id} role="group" aria-label={`Line ${i + 1}`} sx={{ border: 1, borderColor: "divider", borderRadius: 1, p: 2 }}>
                <Stack direction={{ xs: "column", sm: "row" }} spacing={2} sx={{ alignItems: "flex-start" }}>
                  <Controller name={`lines.${i}.itemId`} control={control} render={({ field }) => (
                    <TextField select label="Item" {...field} fullWidth error={!!errors.lines?.[i]?.itemId} helperText={errors.lines?.[i]?.itemId?.message}
                      onChange={(e) => { field.onChange(e.target.value); const it = items.find((x) => x.id === e.target.value); if (it) setValue(`lines.${i}.uom`, it.baseUom); }}>
                      {items.map((it) => <MenuItem key={it.id} value={it.id}>{it.code} – {it.name}</MenuItem>)}
                    </TextField>
                  )} />
                  <TextField label="Quantity" type="number" {...register(`lines.${i}.qty`)} error={!!errors.lines?.[i]?.qty} helperText={errors.lines?.[i]?.qty?.message} />
                  <Controller name={`lines.${i}.uom`} control={control} render={({ field }) => (
                    <TextField select label="Unit" {...field} sx={{ minWidth: 110 }} error={!!errors.lines?.[i]?.uom} helperText={errors.lines?.[i]?.uom?.message}>
                      {(uoms.data ?? []).map((u) => <MenuItem key={u.code} value={u.code}>{u.code}</MenuItem>)}
                    </TextField>
                  )} />
                  {fields.length > 1 && <IconButton aria-label={`Remove line ${i + 1}`} onClick={() => remove(i)}><DeleteIcon /></IconButton>}
                </Stack>
              </Box>
            ))}
            {errors.lines?.message && <Typography color="error">{errors.lines.message}</Typography>}
            <Box><Button onClick={() => append({ ...emptyLine })}>Add line</Button></Box>
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button onClick={onClose}>Cancel</Button>
          <Button type="submit" variant="contained" disabled={create.isPending || update.isPending}>{editing ? "Save" : "Create"}</Button>
        </DialogActions>
      </form>
    </Dialog>
  );
}
