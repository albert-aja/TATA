import { zodResolver } from "@hookform/resolvers/zod";
import { useQuery } from "@tanstack/react-query";
import { Button, Dialog, DialogActions, DialogContent, DialogTitle, FormControlLabel, MenuItem, Stack, Switch, TextField } from "@mui/material";
import { Controller, useForm, useWatch } from "react-hook-form";
import { z } from "zod";
import { orgApi } from "../org/api";
import { useSetItemFactory } from "./hooks";
import type { ItemFactoryRow } from "./types";

const amount = z.string().refine((v) => v === "" || (!Number.isNaN(Number(v)) && Number(v) >= 0), "Enter an amount of 0 or more");
const schema = z.object({
  factoryId: z.string().min(1, "Select a factory"),
  active: z.boolean(),
  defaultWarehouseId: z.string(),
  reorderPoint: amount,
  safetyStock: amount,
});
type Values = z.infer<typeof schema>;

export default function ItemFactoryDialog({ itemId, open, onClose, existing = [] }: { itemId: string; open: boolean; onClose: () => void; existing?: ItemFactoryRow[] }) {
  const factories = useQuery({ queryKey: ["factories"], queryFn: orgApi.factories, enabled: open });
  const save = useSetItemFactory(itemId);
  const { register, control, handleSubmit, setValue, reset, formState: { errors } } = useForm<Values>({
    resolver: zodResolver(schema),
    defaultValues: { factoryId: "", active: true, defaultWarehouseId: "", reorderPoint: "", safetyStock: "" },
  });
  const factoryId = useWatch({ control, name: "factoryId" });
  const warehouses = useQuery({ queryKey: ["warehouses", factoryId], queryFn: () => orgApi.warehousesOfFactory(factoryId), enabled: open && !!factoryId });

  const submit = handleSubmit(async (v) => {
    try {
      await save.mutateAsync({
        factoryId: v.factoryId,
        input: {
          active: v.active,
          defaultWarehouseId: v.defaultWarehouseId || null,
          reorderPoint: v.reorderPoint ? Number(v.reorderPoint) : null,
          safetyStock: v.safetyStock ? Number(v.safetyStock) : null,
        },
      });
      reset();
      onClose();
    } catch {
      // the API client already showed the error
    }
  });

  return (
    <Dialog open={open} onClose={onClose} fullWidth maxWidth="xs">
      <form onSubmit={submit} noValidate>
        <DialogTitle>Set item in a factory</DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ mt: 1 }}>
            <Controller name="factoryId" control={control} render={({ field }) => (
              <TextField select label="Factory" {...field} error={!!errors.factoryId} helperText={errors.factoryId?.message}
                onChange={(e) => {
                  field.onChange(e.target.value);
                  // Start from what is already stored for that factory so saving never blanks existing settings.
                  const row = existing.find((r) => r.factoryId === e.target.value);
                  setValue("active", row?.active ?? true);
                  setValue("defaultWarehouseId", row?.defaultWarehouseId ?? "");
                  setValue("reorderPoint", row?.reorderPoint != null ? String(row.reorderPoint) : "");
                  setValue("safetyStock", row?.safetyStock != null ? String(row.safetyStock) : "");
                }}>
                {(factories.data ?? []).map((f) => <MenuItem key={f.id} value={f.id}>{f.code} – {f.name}</MenuItem>)}
              </TextField>
            )} />
            <Controller name="active" control={control} render={({ field }) => (
              <FormControlLabel label="Active in this factory" control={<Switch checked={field.value} onChange={(e) => field.onChange(e.target.checked)} />} />
            )} />
            <Controller name="defaultWarehouseId" control={control} render={({ field }) => (
              <TextField select label="Default warehouse" {...field} disabled={!factoryId}>
                <MenuItem value="">None</MenuItem>
                {(warehouses.data ?? []).map((w) => <MenuItem key={w.id} value={w.id}>{w.code} – {w.name}</MenuItem>)}
              </TextField>
            )} />
            <TextField label="Reorder point" {...register("reorderPoint")} error={!!errors.reorderPoint} helperText={errors.reorderPoint?.message} />
            <TextField label="Safety stock" {...register("safetyStock")} error={!!errors.safetyStock} helperText={errors.safetyStock?.message} />
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button onClick={onClose}>Cancel</Button>
          <Button type="submit" variant="contained" disabled={save.isPending}>Save</Button>
        </DialogActions>
      </form>
    </Dialog>
  );
}
