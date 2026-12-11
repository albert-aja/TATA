import { zodResolver } from "@hookform/resolvers/zod";
import { Button, Dialog, DialogActions, DialogContent, DialogTitle, MenuItem, Stack, TextField } from "@mui/material";
import { Controller, useForm } from "react-hook-form";
import { z } from "zod";
import { useCreateFactory, useLegalEntities } from "./hooks";

const schema = z.object({
  code: z.string().min(1, "Code is required").max(30, "Code must be at most 30 characters"),
  name: z.string().min(1, "Name is required").max(150, "Name must be at most 150 characters"),
  legalEntityId: z.string().min(1, "Select a legal entity"),
  address: z.string().max(300, "At most 300 characters").optional(),
});
type Values = z.infer<typeof schema>;

export default function FactoryFormDialog({ open, onClose }: { open: boolean; onClose: () => void }) {
  const entities = useLegalEntities();
  const create = useCreateFactory();
  const { register, control, handleSubmit, reset, formState: { errors } } = useForm<Values>({
    resolver: zodResolver(schema),
    defaultValues: { code: "", name: "", legalEntityId: "", address: "" },
  });

  const submit = handleSubmit(async (v) => {
    await create.mutateAsync({ code: v.code, name: v.name, legalEntityId: v.legalEntityId, address: v.address || undefined });
    reset();
    onClose();
  });

  return (
    <Dialog open={open} onClose={onClose} fullWidth maxWidth="xs">
      <form onSubmit={submit} noValidate>
        <DialogTitle>New factory</DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ mt: 1 }}>
            <TextField label="Code" {...register("code")} error={!!errors.code} helperText={errors.code?.message} autoFocus />
            <TextField label="Name" {...register("name")} error={!!errors.name} helperText={errors.name?.message} />
            <Controller name="legalEntityId" control={control} render={({ field }) => (
              <TextField select label="Legal entity" {...field} error={!!errors.legalEntityId} helperText={errors.legalEntityId?.message}>
                {(entities.data ?? []).map((e) => <MenuItem key={e.id} value={e.id}>{e.code} – {e.name}</MenuItem>)}
              </TextField>
            )} />
            <TextField label="Address" {...register("address")} error={!!errors.address} helperText={errors.address?.message} />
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
