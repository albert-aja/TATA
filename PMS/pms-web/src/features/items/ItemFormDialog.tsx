import { useState } from "react";
import { zodResolver } from "@hookform/resolvers/zod";
import {
  Alert, Button, Checkbox, Dialog, DialogActions, DialogContent, DialogTitle, FormControlLabel, MenuItem, Stack, TextField,
} from "@mui/material";
import { Controller, useForm, useWatch } from "react-hook-form";
import { z } from "zod";
import { isValidGtin } from "../../lib/gtin";
import { useCategories, useCreateItem, useUoms, useUpdateItem } from "./hooks";
import { ITEM_KINDS, KIND_LABELS, type Item, type ItemKind } from "./types";

const schema = z.object({
  code: z.string().min(1, "Code is required").max(40, "Code must be at most 40 characters")
    .regex(/^[A-Za-z0-9][A-Za-z0-9._-]*$/, "Letters, digits, . _ - only; start with a letter or digit"),
  name: z.string().min(1, "Name is required").max(200, "Name must be at most 200 characters"),
  kind: z.string().min(1, "Select a kind"),
  baseUom: z.string().min(1, "Select a base unit"),
  categoryId: z.string(),
  isLotTracked: z.boolean(),
  isSerialTracked: z.boolean(),
  shelfLifeDays: z.string().refine((v) => v === "" || (/^\d+$/.test(v) && Number(v) > 0), "Enter a whole number of days above 0"),
  gtin: z.string().refine((v) => v === "" || isValidGtin(v), "Invalid GTIN (length or check digit)"),
  isPurchased: z.boolean(),
  isManufactured: z.boolean(),
  isSoldExternally: z.boolean(),
  standardCost: z.string().refine((v) => v === "" || (!Number.isNaN(Number(v)) && Number(v) >= 0), "Enter an amount of 0 or more"),
});
type Values = z.infer<typeof schema>;

const isConflict = (e: unknown) => (e as { response?: { status?: number } } | null)?.response?.status === 409;

export default function ItemFormDialog({ open, onClose, item }: { open: boolean; onClose: () => void; item?: Item }) {
  const editing = !!item;
  const uoms = useUoms();
  const categories = useCategories();
  const createItem = useCreateItem();
  const updateItem = useUpdateItem(item?.id ?? "");
  const [conflict, setConflict] = useState(false);

  const { register, control, handleSubmit, setValue, reset, formState: { errors } } = useForm<Values>({
    resolver: zodResolver(schema),
    defaultValues: {
      code: item?.code ?? "", name: item?.name ?? "", kind: item?.kind ?? "", baseUom: item?.baseUom ?? "",
      categoryId: item?.categoryId ?? "", isLotTracked: item?.isLotTracked ?? false, isSerialTracked: item?.isSerialTracked ?? false,
      shelfLifeDays: item?.shelfLifeDays ? String(item.shelfLifeDays) : "", gtin: item?.gtin ?? "",
      isPurchased: item?.isPurchased ?? false, isManufactured: item?.isManufactured ?? false, isSoldExternally: item?.isSoldExternally ?? false,
      standardCost: item?.standardCost != null ? String(item.standardCost) : "",
    },
  });
  const lotTracked = useWatch({ control, name: "isLotTracked" });

  const submit = handleSubmit(async (v) => {
    setConflict(false);
    const shared = {
      categoryId: v.categoryId || null,
      isLotTracked: v.isLotTracked,
      isSerialTracked: v.isSerialTracked,
      shelfLifeDays: v.isLotTracked && v.shelfLifeDays ? Number(v.shelfLifeDays) : null,
      gtin: v.gtin || null,
      isPurchased: v.isPurchased,
      isManufactured: v.isManufactured,
      isSoldExternally: v.isSoldExternally,
      standardCost: v.standardCost ? Number(v.standardCost) : null,
    };
    try {
      if (item) {
        await updateItem.mutateAsync({ name: v.name, ...shared, version: item.version });
      } else {
        await createItem.mutateAsync({ code: v.code.toUpperCase(), name: v.name, kind: v.kind as ItemKind, baseUom: v.baseUom, ...shared });
        reset();
      }
      onClose();
    } catch (e) {
      if (isConflict(e)) setConflict(true);
      // other errors already produced a toast in the API client
    }
  });

  const check = (name: "isLotTracked" | "isSerialTracked" | "isPurchased" | "isManufactured" | "isSoldExternally", label: string) => (
    <Controller name={name} control={control} render={({ field }) => (
      <FormControlLabel label={label} control={<Checkbox checked={field.value} onChange={(e) => {
        field.onChange(e.target.checked);
        if (name === "isLotTracked" && !e.target.checked) setValue("shelfLifeDays", "");
      }} />} />
    )} />
  );

  return (
    <Dialog open={open} onClose={onClose} fullWidth maxWidth="sm">
      <form onSubmit={submit} noValidate>
        <DialogTitle>{editing ? "Edit item" : "New item"}</DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ mt: 1 }}>
            {conflict && <Alert severity="warning">This item was changed by someone else. Close the form, reload and try again.</Alert>}
            <TextField label="Code" {...register("code")} disabled={editing} error={!!errors.code} helperText={errors.code?.message} autoFocus={!editing} />
            <TextField label="Name" {...register("name")} error={!!errors.name} helperText={errors.name?.message} />
            <Controller name="kind" control={control} render={({ field }) => (
              <TextField select label="Kind" {...field} disabled={editing} error={!!errors.kind} helperText={errors.kind?.message}>
                {ITEM_KINDS.map((k) => <MenuItem key={k} value={k}>{KIND_LABELS[k]}</MenuItem>)}
              </TextField>
            )} />
            <Controller name="baseUom" control={control} render={({ field }) => (
              <TextField select label="Base unit" {...field} disabled={editing} error={!!errors.baseUom} helperText={errors.baseUom?.message}>
                {(uoms.data ?? []).map((u) => <MenuItem key={u.code} value={u.code}>{u.code} – {u.name}</MenuItem>)}
              </TextField>
            )} />
            <Controller name="categoryId" control={control} render={({ field }) => (
              <TextField select label="Category" {...field}>
                <MenuItem value="">None</MenuItem>
                {(categories.data ?? []).map((c) => <MenuItem key={c.id} value={c.id}>{c.code} – {c.name}</MenuItem>)}
              </TextField>
            )} />
            <Stack direction="row" sx={{ flexWrap: "wrap" }}>
              {check("isLotTracked", "Lot tracked")}
              {check("isSerialTracked", "Serial tracked")}
            </Stack>
            <TextField label="Shelf life (days)" type="number" {...register("shelfLifeDays")} disabled={!lotTracked}
              error={!!errors.shelfLifeDays} helperText={errors.shelfLifeDays?.message ?? "Needs lot tracking (expiry is kept per lot)"} />
            <TextField label="GTIN" {...register("gtin")} error={!!errors.gtin} helperText={errors.gtin?.message} />
            <Stack direction="row" sx={{ flexWrap: "wrap" }}>
              {check("isPurchased", "Purchased")}
              {check("isManufactured", "Manufactured")}
              {check("isSoldExternally", "Sold externally")}
            </Stack>
            <TextField label="Standard cost" {...register("standardCost")} error={!!errors.standardCost} helperText={errors.standardCost?.message} />
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button onClick={onClose}>Cancel</Button>
          <Button type="submit" variant="contained" disabled={createItem.isPending || updateItem.isPending}>{editing ? "Save" : "Create"}</Button>
        </DialogActions>
      </form>
    </Dialog>
  );
}
