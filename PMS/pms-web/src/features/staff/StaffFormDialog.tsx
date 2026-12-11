import { zodResolver } from "@hookform/resolvers/zod";
import { Button, Dialog, DialogActions, DialogContent, DialogTitle, Stack, TextField } from "@mui/material";
import { useForm } from "react-hook-form";
import { z } from "zod";
import { useCreateStaff } from "./hooks";

const schema = z.object({
  issuer: z.string().min(1, "Issuer is required").max(300),
  subject: z.string().min(1, "Subject is required").max(200),
  fullName: z.string().min(1, "Full name is required").max(150),
  email: z.union([z.literal(""), z.email("Enter a valid email")]),
});
type Values = z.infer<typeof schema>;

export default function StaffFormDialog({ open, onClose }: { open: boolean; onClose: () => void }) {
  const create = useCreateStaff();
  const { register, handleSubmit, reset, formState: { errors } } = useForm<Values>({
    resolver: zodResolver(schema),
    defaultValues: { issuer: "", subject: "", fullName: "", email: "" },
  });

  const submit = handleSubmit(async (v) => {
    await create.mutateAsync({ issuer: v.issuer, subject: v.subject, fullName: v.fullName, email: v.email || undefined });
    reset();
    onClose();
  });

  return (
    <Dialog open={open} onClose={onClose} fullWidth maxWidth="sm">
      <form onSubmit={submit} noValidate>
        <DialogTitle>New staff profile</DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ mt: 1 }}>
            <TextField label="Issuer" {...register("issuer")} error={!!errors.issuer} helperText={errors.issuer?.message ?? "Identity provider URL, e.g. the Supabase auth URL"} autoFocus />
            <TextField label="Subject" {...register("subject")} error={!!errors.subject} helperText={errors.subject?.message ?? "The user's id at the identity provider"} />
            <TextField label="Full name" {...register("fullName")} error={!!errors.fullName} helperText={errors.fullName?.message} />
            <TextField label="Email" {...register("email")} error={!!errors.email} helperText={errors.email?.message} />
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
