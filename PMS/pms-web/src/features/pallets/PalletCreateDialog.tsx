import { useState } from "react";
import { zodResolver } from "@hookform/resolvers/zod";
import { useQuery } from "@tanstack/react-query";
import { Alert, Button, Dialog, DialogActions, DialogContent, DialogTitle, MenuItem, Stack, TextField } from "@mui/material";
import { Controller, useForm, useWatch } from "react-hook-form";
import { z } from "zod";
import { orgApi } from "../org/api";
import { useCreatePallet } from "./hooks";
import { apiMessage } from "./util";

const schema = z.object({ warehouseId: z.string().min(1, "Select a warehouse"), binId: z.string() });
type Values = z.infer<typeof schema>;

export default function PalletCreateDialog({ open, onClose, onCreated }: { open: boolean; onClose: () => void; onCreated: (id: string) => void }) {
  const warehouses = useQuery({ queryKey: ["all-warehouses"], queryFn: orgApi.warehouses, enabled: open });
  const create = useCreatePallet();
  const [serverError, setServerError] = useState<string | null>(null);
  // One key per attempt: if the answer is lost and the user clicks again, the server returns the same pallet instead of a second one.
  const [key, setKey] = useState(() => crypto.randomUUID());
  const { control, handleSubmit, formState: { errors } } = useForm<Values>({ resolver: zodResolver(schema), defaultValues: { warehouseId: "", binId: "" } });
  const warehouseId = useWatch({ control, name: "warehouseId" });
  const bins = useQuery({ queryKey: ["bins", warehouseId], queryFn: () => orgApi.bins(warehouseId), enabled: open && !!warehouseId });

  const submit = handleSubmit(async (v) => {
    setServerError(null);
    try {
      const pallet = await create.mutateAsync({ input: { warehouseId: v.warehouseId, binId: v.binId || null }, key });
      setKey(crypto.randomUUID());
      onCreated(pallet.id);
    } catch (e) {
      setServerError(apiMessage(e, "Could not create the pallet"));
    }
  });

  return (
    <Dialog open={open} onClose={onClose} fullWidth maxWidth="xs">
      <form onSubmit={submit} noValidate>
        <DialogTitle>New pallet</DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ mt: 1 }}>
            {serverError && <Alert severity="error">{serverError}</Alert>}
            <Controller name="warehouseId" control={control} render={({ field }) => (
              <TextField select label="Warehouse" {...field} error={!!errors.warehouseId} helperText={errors.warehouseId?.message}>
                {(warehouses.data ?? []).map((w) => <MenuItem key={w.id} value={w.id}>{w.code} – {w.name}</MenuItem>)}
              </TextField>
            )} />
            <Controller name="binId" control={control} render={({ field }) => (
              <TextField select label="Bin" {...field} disabled={!warehouseId}>
                <MenuItem value="">No bin yet</MenuItem>
                {(bins.data ?? []).map((b) => <MenuItem key={b.id} value={b.id}>{b.code}</MenuItem>)}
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
