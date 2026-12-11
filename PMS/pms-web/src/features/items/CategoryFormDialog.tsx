import { zodResolver } from "@hookform/resolvers/zod";
import { Button, Dialog, DialogActions, DialogContent, DialogTitle, MenuItem, Stack, TextField } from "@mui/material";
import { Controller, useForm } from "react-hook-form";
import { z } from "zod";
import { useCategories, useCreateCategory } from "./hooks";

const schema = z.object({
  code: z.string().min(1, "Code is required").max(40).regex(/^[A-Za-z0-9][A-Za-z0-9._-]*$/, "Letters, digits, . _ - only"),
  name: z.string().min(1, "Name is required").max(150),
  parentId: z.string(),
});
type Values = z.infer<typeof schema>;

export default function CategoryFormDialog({ open, onClose }: { open: boolean; onClose: () => void }) {
  const categories = useCategories();
  const create = useCreateCategory();
  const { register, control, handleSubmit, reset, formState: { errors } } = useForm<Values>({
    resolver: zodResolver(schema), defaultValues: { code: "", name: "", parentId: "" },
  });
  const submit = handleSubmit(async (v) => {
    try {
      await create.mutateAsync({ code: v.code.toUpperCase(), name: v.name, parentId: v.parentId || null });
      reset();
      onClose();
    } catch { /* toast already shown */ }
  });
  return (
    <Dialog open={open} onClose={onClose} fullWidth maxWidth="xs">
      <form onSubmit={submit} noValidate>
        <DialogTitle>New category</DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ mt: 1 }}>
            <TextField label="Code" {...register("code")} error={!!errors.code} helperText={errors.code?.message} autoFocus />
            <TextField label="Name" {...register("name")} error={!!errors.name} helperText={errors.name?.message} />
            <Controller name="parentId" control={control} render={({ field }) => (
              <TextField select label="Parent" {...field}>
                <MenuItem value="">None (top level)</MenuItem>
                {(categories.data ?? []).map((c) => <MenuItem key={c.id} value={c.id}>{c.code} – {c.name}</MenuItem>)}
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
