import { zodResolver } from "@hookform/resolvers/zod";
import { Button, Dialog, DialogActions, DialogContent, DialogTitle, MenuItem, Stack, TextField } from "@mui/material";
import { Controller, useForm } from "react-hook-form";
import { z } from "zod";
import { useCreateUom } from "./hooks";

const DIMENSIONS = ["COUNT", "MASS", "LENGTH", "VOLUME", "PACK"] as const;
const schema = z.object({
  code: z.string().min(1, "Code is required").max(10, "At most 10 characters").regex(/^[A-Za-z0-9]+$/, "Letters and digits only"),
  name: z.string().min(1, "Name is required").max(60),
  dimension: z.enum(DIMENSIONS, "Select a dimension"),
});
type Values = z.infer<typeof schema>;

export default function UomFormDialog({ open, onClose }: { open: boolean; onClose: () => void }) {
  const create = useCreateUom();
  const { register, control, handleSubmit, reset, formState: { errors } } = useForm<Values>({
    resolver: zodResolver(schema), defaultValues: { code: "", name: "", dimension: undefined },
  });
  const submit = handleSubmit(async (v) => {
    try {
      await create.mutateAsync({ code: v.code.toUpperCase(), name: v.name, dimension: v.dimension });
      reset();
      onClose();
    } catch { /* toast already shown */ }
  });
  return (
    <Dialog open={open} onClose={onClose} fullWidth maxWidth="xs">
      <form onSubmit={submit} noValidate>
        <DialogTitle>New unit of measure</DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ mt: 1 }}>
            <TextField label="Code" {...register("code")} error={!!errors.code} helperText={errors.code?.message} autoFocus />
            <TextField label="Name" {...register("name")} error={!!errors.name} helperText={errors.name?.message} />
            <Controller name="dimension" control={control} render={({ field }) => (
              <TextField select label="Dimension" {...field} value={field.value ?? ""} error={!!errors.dimension} helperText={errors.dimension?.message}>
                {DIMENSIONS.map((d) => <MenuItem key={d} value={d}>{d}</MenuItem>)}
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
