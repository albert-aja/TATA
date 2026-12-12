import { useState } from "react";
import { zodResolver } from "@hookform/resolvers/zod";
import { Alert, Button, Dialog, DialogActions, DialogContent, DialogTitle, Stack, TextField } from "@mui/material";
import { useForm } from "react-hook-form";
import { z } from "zod";
import { useCreateSupplier, useUpdateSupplier } from "./hooks";
import type { Supplier } from "./types";

const schema = z.object({
  code: z.string().trim().min(1, "Code is required").max(30, "At most 30 characters").regex(/^[A-Za-z0-9][A-Za-z0-9._-]*$/, "Letters, digits, . _ - only"),
  name: z.string().trim().min(1, "Name is required").max(150, "At most 150 characters"),
  contact: z.string().max(200, "At most 200 characters"),
  paymentTerms: z.string().max(100, "At most 100 characters"),
});
type Values = z.infer<typeof schema>;

export default function SupplierFormDialog({ open, onClose, supplier }: { open: boolean; onClose: () => void; supplier?: Supplier }) {
  const editing = !!supplier;
  const create = useCreateSupplier();
  const update = useUpdateSupplier(supplier?.id ?? "");
  const [serverError, setServerError] = useState<string | null>(null);
  const { register, handleSubmit, reset, formState: { errors } } = useForm<Values>({
    resolver: zodResolver(schema),
    defaultValues: { code: supplier?.code ?? "", name: supplier?.name ?? "", contact: supplier?.contact ?? "", paymentTerms: supplier?.paymentTerms ?? "" },
  });

  const submit = handleSubmit(async (v) => {
    setServerError(null);
    try {
      if (supplier) {
        await update.mutateAsync({ name: v.name.trim(), contact: v.contact.trim() || undefined, paymentTerms: v.paymentTerms.trim() || undefined, version: supplier.version });
      } else {
        await create.mutateAsync({ code: v.code.trim().toUpperCase(), name: v.name.trim(), ...(v.contact.trim() ? { contact: v.contact.trim() } : {}), ...(v.paymentTerms.trim() ? { paymentTerms: v.paymentTerms.trim() } : {}) });
        reset({ code: "", name: "", contact: "", paymentTerms: "" });
      }
      onClose();
    } catch (e) {
      setServerError((e as { response?: { data?: { message?: string } } })?.response?.data?.message ?? "Could not save the supplier");
    }
  });

  return (
    <Dialog open={open} onClose={onClose} fullWidth maxWidth="xs">
      <form onSubmit={submit} noValidate>
        <DialogTitle>{editing ? `Edit ${supplier.code}` : "New supplier"}</DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ mt: 1 }}>
            {serverError && <Alert severity="error">{serverError}</Alert>}
            <TextField label="Code" {...register("code")} disabled={editing} error={!!errors.code} helperText={errors.code?.message} autoFocus={!editing} />
            <TextField label="Name" {...register("name")} error={!!errors.name} helperText={errors.name?.message} />
            <TextField label="Contact" {...register("contact")} error={!!errors.contact} helperText={errors.contact?.message} />
            <TextField label="Payment terms" {...register("paymentTerms")} error={!!errors.paymentTerms} helperText={errors.paymentTerms?.message} />
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button onClick={onClose}>Cancel</Button>
          <Button type="submit" variant="contained" disabled={create.isPending || update.isPending}>{editing ? "Save" : "Create"}</Button>
        </DialogActions>
      </form>
    </Dialog>
  );
}
