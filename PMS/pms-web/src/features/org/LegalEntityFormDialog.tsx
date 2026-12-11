import { zodResolver } from "@hookform/resolvers/zod";
import { Button, Dialog, DialogActions, DialogContent, DialogTitle, Stack, TextField } from "@mui/material";
import { useForm } from "react-hook-form";
import { z } from "zod";
import { useCreateLegalEntity } from "./hooks";

const schema = z.object({
  code: z.string().min(1, "Code is required").max(30, "Code must be at most 30 characters"),
  name: z.string().min(1, "Name is required").max(150, "Name must be at most 150 characters"),
  registrationNo: z.string().max(60, "At most 60 characters").optional(),
});
type Values = z.infer<typeof schema>;

export default function LegalEntityFormDialog({ open, onClose }: { open: boolean; onClose: () => void }) {
  const create = useCreateLegalEntity();
  const { register, handleSubmit, reset, formState: { errors } } = useForm<Values>({ resolver: zodResolver(schema), defaultValues: { code: "", name: "", registrationNo: "" } });

  const submit = handleSubmit(async (v) => {
    await create.mutateAsync({ code: v.code, name: v.name, registrationNo: v.registrationNo || undefined });
    reset();
    onClose();
  });

  return (
    <Dialog open={open} onClose={onClose} fullWidth maxWidth="xs">
      <form onSubmit={submit} noValidate>
        <DialogTitle>New legal entity</DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ mt: 1 }}>
            <TextField label="Code" {...register("code")} error={!!errors.code} helperText={errors.code?.message} autoFocus />
            <TextField label="Name" {...register("name")} error={!!errors.name} helperText={errors.name?.message} />
            <TextField label="Registration no." {...register("registrationNo")} error={!!errors.registrationNo} helperText={errors.registrationNo?.message} />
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
