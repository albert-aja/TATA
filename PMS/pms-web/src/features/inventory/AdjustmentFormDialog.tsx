import { useMemo, useState } from "react";
import { zodResolver } from "@hookform/resolvers/zod";
import { useQuery } from "@tanstack/react-query";
import {
  Alert, Box, Button, Dialog, DialogActions, DialogContent, DialogTitle, IconButton, MenuItem, Stack, TextField, Typography,
} from "@mui/material";
import DeleteIcon from "@mui/icons-material/Delete";
import { Controller, useFieldArray, useForm, useWatch, type Control } from "react-hook-form";
import { z } from "zod";
import { itemsApi } from "../items/api";
import type { Item } from "../items/types";
import { orgApi } from "../org/api";
import { useCreateAdjustment, useUpdateAdjustment } from "./hooks";
import type { Adjustment, AdjustmentInput } from "./types";

const lineSchema = z.object({
  itemId: z.string().min(1, "Select an item"),
  binId: z.string(),
  qty: z.string(),
  uom: z.string(),
  lotNo: z.string(),
  manufacturedAt: z.string(),
  expiresAt: z.string(),
  serials: z.string(),
});
const formSchema = z.object({
  warehouseId: z.string().min(1, "Select a warehouse"),
  reason: z.string().trim().min(1, "Reason is required").max(300, "At most 300 characters"),
  lines: z.array(lineSchema).min(1, "Add at least one line"),
});
type Values = z.infer<typeof formSchema>;
type LineValues = Values["lines"][number];

const emptyLine: LineValues = { itemId: "", binId: "", qty: "", uom: "", lotNo: "", manufacturedAt: "", expiresAt: "", serials: "" };
const serialList = (text: string) => text.split(/\r?\n|,/).map((s) => s.trim()).filter(Boolean);
const date = (s: string) => (s ? `${s}T00:00:00.000Z` : null);

/** Per-line rules that depend on the chosen item's tracking (mirrors the backend posting rules). */
function validateLines(values: Values, items: Item[], ctx: z.RefinementCtx) {
  values.lines.forEach((l, i) => {
    const item = items.find((x) => x.id === l.itemId);
    const q = l.qty.trim() === "" ? NaN : Number(l.qty);
    const fail = (field: string, message: string) => ctx.addIssue({ code: "custom", path: ["lines", i, field], message });
    if (Number.isNaN(q)) fail("qty", "Enter a quantity");
    else if (q === 0) fail("qty", "Quantity must not be zero");
    if (!item) return;
    if (item.isLotTracked && !l.lotNo.trim()) fail("lotNo", "Lot number is required");
    if (item.isSerialTracked && !Number.isNaN(q) && q !== 0) {
      if (!Number.isInteger(q)) fail("qty", "Quantity must be a whole number for serial tracked items");
      else if (serialList(l.serials).length !== Math.abs(q)) fail("serials", `Enter ${Math.abs(q)} serial numbers (one per line)`);
    }
  });
}

function LineFields({ index, control, items, bins, uoms, errors, onRemove, canRemove, setUom }: {
  index: number; control: Control<Values>; items: Item[]; bins: { id: string; code: string }[]; uoms: { code: string }[];
  errors: Partial<Record<keyof LineValues, { message?: string }>> | undefined; onRemove: () => void; canRemove: boolean; setUom: (uom: string) => void;
}) {
  const itemId = useWatch({ control, name: `lines.${index}.itemId` });
  const item = items.find((i) => i.id === itemId);
  return (
    <Box role="group" aria-label={`Line ${index + 1}`} sx={{ border: 1, borderColor: "divider", borderRadius: 1, p: 2 }}>
      <Stack spacing={2}>
        <Stack direction="row" spacing={1} sx={{ alignItems: "flex-start" }}>
          <Controller name={`lines.${index}.itemId`} control={control} render={({ field }) => (
            <TextField select label="Item" {...field} fullWidth error={!!errors?.itemId} helperText={errors?.itemId?.message}
              onChange={(e) => { field.onChange(e.target.value); const it = items.find((x) => x.id === e.target.value); if (it) setUom(it.baseUom); }}>
              {items.map((i) => <MenuItem key={i.id} value={i.id}>{i.code} – {i.name}</MenuItem>)}
            </TextField>
          )} />
          {canRemove && <IconButton aria-label={`Remove line ${index + 1}`} onClick={onRemove}><DeleteIcon /></IconButton>}
        </Stack>
        <Stack direction={{ xs: "column", sm: "row" }} spacing={2}>
          <Controller name={`lines.${index}.qty`} control={control} render={({ field }) => (
            <TextField label="Quantity" type="number" {...field} error={!!errors?.qty} helperText={errors?.qty?.message ?? "Positive adds stock, negative removes it"} />
          )} />
          <Controller name={`lines.${index}.uom`} control={control} render={({ field }) => (
            <TextField select label="Unit" {...field} sx={{ minWidth: 110 }}>{uoms.map((u) => <MenuItem key={u.code} value={u.code}>{u.code}</MenuItem>)}</TextField>
          )} />
          <Controller name={`lines.${index}.binId`} control={control} render={({ field }) => (
            <TextField select label="Bin" {...field} sx={{ minWidth: 140 }}>
              <MenuItem value="">No bin</MenuItem>
              {bins.map((b) => <MenuItem key={b.id} value={b.id}>{b.code}</MenuItem>)}
            </TextField>
          )} />
        </Stack>
        {item?.isLotTracked && (
          <Stack direction={{ xs: "column", sm: "row" }} spacing={2}>
            <Controller name={`lines.${index}.lotNo`} control={control} render={({ field }) => (
              <TextField label="Lot number" {...field} error={!!errors?.lotNo} helperText={errors?.lotNo?.message} />
            )} />
            <Controller name={`lines.${index}.manufacturedAt`} control={control} render={({ field }) => (
              <TextField label="Manufactured on" type="date" {...field} slotProps={{ inputLabel: { shrink: true } }} />
            )} />
            <Controller name={`lines.${index}.expiresAt`} control={control} render={({ field }) => (
              <TextField label="Expires on" type="date" {...field} slotProps={{ inputLabel: { shrink: true } }} />
            )} />
          </Stack>
        )}
        {item?.isSerialTracked && (
          <Controller name={`lines.${index}.serials`} control={control} render={({ field }) => (
            <TextField label="Serial numbers" multiline minRows={2} {...field} error={!!errors?.serials} helperText={errors?.serials?.message ?? "One per line"} />
          )} />
        )}
      </Stack>
    </Box>
  );
}

export default function AdjustmentFormDialog({ open, onClose, adjustment }: { open: boolean; onClose: () => void; adjustment?: Adjustment }) {
  const editing = !!adjustment;
  const warehouses = useQuery({ queryKey: ["all-warehouses"], queryFn: orgApi.warehouses, enabled: open });
  const itemsQuery = useQuery({ queryKey: ["items", {}], queryFn: () => itemsApi.list({}), enabled: open });
  const uomsQuery = useQuery({ queryKey: ["uoms"], queryFn: itemsApi.uoms, enabled: open });
  const items = useMemo(() => itemsQuery.data ?? [], [itemsQuery.data]);
  const create = useCreateAdjustment();
  const update = useUpdateAdjustment(adjustment?.id ?? "");
  const [serverError, setServerError] = useState<string | null>(null);

  const resolver = useMemo(() => zodResolver(formSchema.superRefine((v, ctx) => validateLines(v, items, ctx))), [items]);
  const { control, register, handleSubmit, reset, setValue, formState: { errors } } = useForm<Values>({
    resolver,
    defaultValues: adjustment
      ? {
        warehouseId: adjustment.warehouseId, reason: adjustment.reason,
        lines: adjustment.lines.map((l) => ({
          itemId: l.itemId, binId: l.binId ?? "", qty: String(l.qtyDelta), uom: l.uom, lotNo: l.lotNo ?? "",
          manufacturedAt: l.manufacturedAt ? l.manufacturedAt.slice(0, 10) : "", expiresAt: l.expiresAt ? l.expiresAt.slice(0, 10) : "", serials: l.serials.join("\n"),
        })),
      }
      : { warehouseId: "", reason: "", lines: [{ ...emptyLine }] },
  });
  const { fields, append, remove } = useFieldArray({ control, name: "lines" });
  const warehouseId = useWatch({ control, name: "warehouseId" });
  const bins = useQuery({ queryKey: ["bins", warehouseId], queryFn: () => orgApi.bins(warehouseId), enabled: open && !!warehouseId });

  const submit = handleSubmit(async (v) => {
    setServerError(null);
    const payload: AdjustmentInput = {
      warehouseId: v.warehouseId,
      reason: v.reason.trim(),
      lines: v.lines.map((l) => {
        const item = items.find((i) => i.id === l.itemId);
        return {
          itemId: l.itemId, binId: l.binId || null, lotNo: item?.isLotTracked ? l.lotNo.trim() : null,
          manufacturedAt: item?.isLotTracked ? date(l.manufacturedAt) : null, expiresAt: item?.isLotTracked ? date(l.expiresAt) : null,
          qtyDelta: Number(l.qty), uom: l.uom || item?.baseUom || "", serials: item?.isSerialTracked ? serialList(l.serials) : [],
        };
      }),
    };
    try {
      if (adjustment) await update.mutateAsync(payload);
      else {
        await create.mutateAsync(payload);
        reset({ warehouseId: "", reason: "", lines: [{ ...emptyLine }] });
      }
      onClose();
    } catch (e) {
      setServerError((e as { response?: { data?: { message?: string } } })?.response?.data?.message ?? null);
    }
  });

  return (
    <Dialog open={open} onClose={onClose} fullWidth maxWidth="md">
      <form onSubmit={submit} noValidate>
        <DialogTitle>{editing ? `Edit ${adjustment.no}` : "New stock adjustment"}</DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ mt: 1 }}>
            {serverError && <Alert severity="error">{serverError}</Alert>}
            <Controller name="warehouseId" control={control} render={({ field }) => (
              <TextField select label="Warehouse" {...field} disabled={editing} error={!!errors.warehouseId} helperText={errors.warehouseId?.message}>
                {(warehouses.data ?? []).map((w) => <MenuItem key={w.id} value={w.id}>{w.code} – {w.name}</MenuItem>)}
              </TextField>
            )} />
            <TextField label="Reason" {...register("reason")} error={!!errors.reason} helperText={errors.reason?.message} />
            <Typography variant="subtitle1">Lines</Typography>
            {fields.map((f, i) => (
              <LineFields key={f.id} index={i} control={control} items={items} bins={bins.data ?? []} uoms={uomsQuery.data ?? []}
                errors={errors.lines?.[i] as never} canRemove={fields.length > 1} onRemove={() => remove(i)}
                setUom={(uom) => setValue(`lines.${i}.uom`, uom)} />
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
