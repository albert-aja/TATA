import { useMemo, useState } from "react";
import { zodResolver } from "@hookform/resolvers/zod";
import { useQuery } from "@tanstack/react-query";
import { Alert, Box, Button, Dialog, DialogActions, DialogContent, DialogTitle, IconButton, MenuItem, Stack, TextField, Typography } from "@mui/material";
import DeleteIcon from "@mui/icons-material/Delete";
import { Controller, useFieldArray, useForm, useWatch, type Control } from "react-hook-form";
import { z } from "zod";
import { itemsApi } from "../items/api";
import type { Item } from "../items/types";
import { useReplaceContents } from "./hooks";
import type { Pallet, PalletContentInput } from "./types";
import { apiMessage } from "./util";

const CLASSES = ["RAW", "WIP", "FG", "REJECTED", "SCRAP", "PACKAGING"] as const;
const lineSchema = z.object({ itemId: z.string().min(1, "Select an item"), qty: z.string(), inventoryClass: z.string(), lotNo: z.string(), serials: z.string() });
const schema = z.object({ lines: z.array(lineSchema) });
type Values = z.infer<typeof schema>;
const serialList = (t: string) => t.split(/\r?\n|,/).map((s) => s.trim()).filter(Boolean);

function checks(v: Values, items: Item[], ctx: z.RefinementCtx) {
  v.lines.forEach((l, i) => {
    const fail = (field: string, message: string) => ctx.addIssue({ code: "custom", path: ["lines", i, field], message });
    const q = l.qty.trim() === "" ? NaN : Number(l.qty);
    if (Number.isNaN(q)) fail("qty", "Enter a quantity");
    else if (q <= 0) fail("qty", "Quantity must be greater than zero");
    const item = items.find((x) => x.id === l.itemId);
    if (!item) return;
    if (item.isLotTracked && !l.lotNo.trim()) fail("lotNo", "Lot number is required");
    if (item.isSerialTracked && !Number.isNaN(q) && q > 0) {
      if (!Number.isInteger(q)) fail("qty", "Quantity must be a whole number for serial tracked items");
      else if (serialList(l.serials).length !== q) fail("serials", `Enter ${q} serial numbers (one per line)`);
    }
  });
}

function LineFields({ index, control, items, errors, canRemove, onRemove }: {
  index: number; control: Control<Values>; items: Item[]; errors: Partial<Record<keyof Values["lines"][number], { message?: string }>> | undefined; canRemove: boolean; onRemove: () => void;
}) {
  const itemId = useWatch({ control, name: `lines.${index}.itemId` });
  const item = items.find((i) => i.id === itemId);
  return (
    <Box role="group" aria-label={`Line ${index + 1}`} sx={{ border: 1, borderColor: "divider", borderRadius: 1, p: 2 }}>
      <Stack spacing={2}>
        <Stack direction="row" spacing={1} sx={{ alignItems: "flex-start" }}>
          <Controller name={`lines.${index}.itemId`} control={control} render={({ field }) => (
            <TextField select label="Item" {...field} fullWidth error={!!errors?.itemId} helperText={errors?.itemId?.message}>
              {items.map((i) => <MenuItem key={i.id} value={i.id}>{i.code} – {i.name}</MenuItem>)}
            </TextField>
          )} />
          {canRemove && <IconButton aria-label={`Remove line ${index + 1}`} onClick={onRemove}><DeleteIcon /></IconButton>}
        </Stack>
        <Stack direction={{ xs: "column", sm: "row" }} spacing={2}>
          <Controller name={`lines.${index}.qty`} control={control} render={({ field }) => (
            <TextField label="Quantity" type="number" {...field} error={!!errors?.qty} helperText={errors?.qty?.message ?? (item ? `in ${item.baseUom}` : undefined)} />
          )} />
          <Controller name={`lines.${index}.inventoryClass`} control={control} render={({ field }) => (
            <TextField select label="Class" {...field} sx={{ minWidth: 150 }}>{CLASSES.map((c) => <MenuItem key={c} value={c}>{c}</MenuItem>)}</TextField>
          )} />
          {item?.isLotTracked && (
            <Controller name={`lines.${index}.lotNo`} control={control} render={({ field }) => (
              <TextField label="Lot number" {...field} error={!!errors?.lotNo} helperText={errors?.lotNo?.message} />
            )} />
          )}
        </Stack>
        {item?.isSerialTracked && (
          <Controller name={`lines.${index}.serials`} control={control} render={({ field }) => (
            <TextField label="Serial numbers" multiline minRows={2} {...field} error={!!errors?.serials} helperText={errors?.serials?.message ?? "One per line"} />
          )} />
        )}
      </Stack>
    </Box>
  );
}

export default function PalletContentsDialog({ open, onClose, pallet }: { open: boolean; onClose: () => void; pallet: Pallet }) {
  const itemsQuery = useQuery({ queryKey: ["items", {}], queryFn: () => itemsApi.list({}), enabled: open });
  const items = useMemo(() => itemsQuery.data ?? [], [itemsQuery.data]);
  const save = useReplaceContents(pallet.id);
  const [serverError, setServerError] = useState<string | null>(null);
  const resolver = useMemo(() => zodResolver(schema.superRefine((v, ctx) => checks(v, items, ctx))), [items]);
  const { control, handleSubmit, formState: { errors } } = useForm<Values>({
    resolver,
    defaultValues: { lines: pallet.contents.map((c) => ({ itemId: c.itemId, qty: String(c.qty), inventoryClass: c.inventoryClass, lotNo: c.lotNo ?? "", serials: c.serials.join("\n") })) },
  });
  const { fields, append, remove } = useFieldArray({ control, name: "lines" });

  const submit = handleSubmit(async (v) => {
    setServerError(null);
    const lines: PalletContentInput[] = v.lines.map((l) => {
      const item = items.find((i) => i.id === l.itemId);
      return {
        itemId: l.itemId, qty: Number(l.qty), inventoryClass: l.inventoryClass,
        ...(item?.isLotTracked ? { lotNo: l.lotNo.trim() } : {}), ...(item?.isSerialTracked ? { serials: serialList(l.serials) } : {}),
      };
    });
    try {
      await save.mutateAsync(lines);
      onClose();
    } catch (e) {
      setServerError(apiMessage(e, "Could not save the pallet contents"));
    }
  });

  return (
    <Dialog open={open} onClose={onClose} fullWidth maxWidth="md">
      <form onSubmit={submit} noValidate>
        <DialogTitle>Contents of pallet {pallet.code}</DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ mt: 1 }}>
            {serverError && <Alert severity="error">{serverError}</Alert>}
            <Typography color="text.secondary">Only stock that is in this pallet&apos;s bin and not on another pallet can be added. Saving replaces the whole list.</Typography>
            {fields.map((f, i) => (
              <LineFields key={f.id} index={i} control={control} items={items} errors={errors.lines?.[i] as never} canRemove onRemove={() => remove(i)} />
            ))}
            <Box><Button onClick={() => append({ itemId: "", qty: "", inventoryClass: "RAW", lotNo: "", serials: "" })}>Add line</Button></Box>
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button onClick={onClose}>Cancel</Button>
          <Button type="submit" variant="contained" disabled={save.isPending || itemsQuery.isLoading}>Save</Button>
        </DialogActions>
      </form>
    </Dialog>
  );
}
