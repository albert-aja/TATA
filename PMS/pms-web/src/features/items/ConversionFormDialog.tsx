import { useState } from "react";
import { zodResolver } from "@hookform/resolvers/zod";
import { useQuery } from "@tanstack/react-query";
import { Alert, Button, Dialog, DialogActions, DialogContent, DialogTitle, MenuItem, Stack, TextField } from "@mui/material";
import { Controller, useForm } from "react-hook-form";
import { z } from "zod";
import { itemsApi } from "./api";
import { useCreateConversion, useUoms } from "./hooks";

const schema = z.object({
  fromUom: z.string().min(1, "Select the unit to convert from"),
  toUom: z.string().min(1, "Select the unit to convert to"),
  factor: z.string()
    .refine((v) => v !== "" && !Number.isNaN(Number(v)) && Number(v) > 0, "Factor must be above 0")
    .refine((v) => /^\d{1,12}(\.\d{1,6})?$/.test(v), "Use up to 12 digits before and 6 decimals after the point"),
  itemId: z.string(),
});
type Values = z.infer<typeof schema>;

export default function ConversionFormDialog({ open, onClose }: { open: boolean; onClose: () => void }) {
  const uoms = useUoms();
  const items = useQuery({ queryKey: ["items", {}], queryFn: () => itemsApi.list({}), enabled: open });
  const create = useCreateConversion();
  const [serverError, setServerError] = useState<string | null>(null);
  const { register, control, handleSubmit, reset, formState: { errors } } = useForm<Values>({
    resolver: zodResolver(schema), defaultValues: { fromUom: "", toUom: "", factor: "", itemId: "" },
  });

  const submit = handleSubmit(async (v) => {
    setServerError(null);
    try {
      await create.mutateAsync({ ...(v.itemId ? { itemId: v.itemId } : {}), fromUom: v.fromUom, toUom: v.toUom, factor: Number(v.factor) });
      reset();
      onClose();
    } catch (e) {
      setServerError((e as { response?: { data?: { message?: string } } })?.response?.data?.message ?? "Could not create the conversion");
    }
  });

  const unitSelect = (name: "fromUom" | "toUom", label: string, error?: string) => (
    <Controller name={name} control={control} render={({ field }) => (
      <TextField select label={label} {...field} error={!!error} helperText={error}>
        {(uoms.data ?? []).map((u) => <MenuItem key={u.code} value={u.code}>{u.code} – {u.name}</MenuItem>)}
      </TextField>
    )} />
  );

  return (
    <Dialog open={open} onClose={onClose} fullWidth maxWidth="xs">
      <form onSubmit={submit} noValidate>
        <DialogTitle>New conversion</DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ mt: 1 }}>
            {serverError && <Alert severity="error">{serverError}</Alert>}
            {unitSelect("fromUom", "From unit", errors.fromUom?.message)}
            {unitSelect("toUom", "To unit", errors.toUom?.message)}
            <TextField label="Factor" {...register("factor")} error={!!errors.factor} helperText={errors.factor?.message ?? "1 from-unit = factor × to-unit"} />
            <Controller name="itemId" control={control} render={({ field }) => (
              <TextField select label="Item (optional)" {...field} helperText="Leave empty for a global conversion (same dimension only)">
                <MenuItem value="">Global</MenuItem>
                {(items.data ?? []).map((i) => <MenuItem key={i.id} value={i.id}>{i.code} – {i.name}</MenuItem>)}
              </TextField>
            )} />
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button onClick={onClose}>Cancel</Button>
          <Button type="submit" variant="contained" disabled={create.isPending}>Create</Button>
        </DialogActions>
      </form>
    </Dialog>
  );
}
