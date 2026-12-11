import { zodResolver } from "@hookform/resolvers/zod";
import { Button, Dialog, DialogActions, DialogContent, DialogTitle, MenuItem, Stack, TextField } from "@mui/material";
import { Controller, useForm } from "react-hook-form";
import { z } from "zod";
import { useCreateWarehouse } from "./hooks";
import { WAREHOUSE_TYPES } from "./types";

const schema = z.object({
  code: z.string().min(1, "Code is required").max(30, "Code must be at most 30 characters"),
  name: z.string().min(1, "Name is required").max(150, "Name must be at most 150 characters"),
  type: z.enum(WAREHOUSE_TYPES),
});
type Values = z.infer<typeof schema>;

export default function WarehouseFormDialog({ factoryId, open, onClose }: { factoryId: string; open: boolean; onClose: () => void }) {
  const create = useCreateWarehouse(factoryId);
  const { register, control, handleSubmit, reset, formState: { errors } } = useForm<Values>({
    resolver: zodResolver(schema),
    defaultValues: { code: "", name: "", type: "MIXED" },
  });

  const submit = handleSubmit(async (v) => {
    await create.mutateAsync({ code: v.code, name: v.name, type: v.type });
    reset();
    onClose();
  });

  return (
    <Dialog open={open} onClose={onClose} fullWidth maxWidth="xs">
      <form onSubmit={submit} noValidate>
        <DialogTitle>New warehouse</DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ mt: 1 }}>
            <TextField label="Code" {...register("code")} error={!!errors.code} helperText={errors.code?.message} autoFocus />
            <TextField label="Name" {...register("name")} error={!!errors.name} helperText={errors.name?.message} />
            <Controller name="type" control={control} render={({ field }) => (
              <TextField select label="Type" {...field}>
                {WAREHOUSE_TYPES.map((t) => <MenuItem key={t} value={t}>{t}</MenuItem>)}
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
