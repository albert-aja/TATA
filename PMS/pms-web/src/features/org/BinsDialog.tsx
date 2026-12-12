import { useState } from "react";
import { zodResolver } from "@hookform/resolvers/zod";
import {
  Alert, Button, Dialog, DialogActions, DialogContent, DialogTitle, Paper, Stack, Table, TableBody, TableCell, TableContainer, TableHead, TableRow, TextField, Typography,
} from "@mui/material";
import { useForm } from "react-hook-form";
import { z } from "zod";
import { useAuthStore } from "../../store/authStore";
import { useBins, useCreateBin } from "./hooks";
import type { BinInput, Warehouse } from "./types";

const part = z.string().max(20, "At most 20 characters");
const schema = z.object({
  code: z.string().trim().min(1, "Code is required").max(40, "At most 40 characters"),
  zone: part, aisle: part, rack: part, level: part, position: part,
  binType: z.string().max(30, "At most 30 characters"),
});
type Values = z.infer<typeof schema>;
const blank: Values = { code: "", zone: "", aisle: "", rack: "", level: "", position: "", binType: "" };

export default function BinsDialog({ warehouse, open, onClose }: { warehouse: Warehouse; open: boolean; onClose: () => void }) {
  const canManage = useAuthStore((s) => s.hasPermission("ORG_MANAGE"));
  const bins = useBins(warehouse.id, open);
  const create = useCreateBin(warehouse.id);
  const [serverError, setServerError] = useState<string | null>(null);
  const { register, handleSubmit, reset, formState: { errors } } = useForm<Values>({ resolver: zodResolver(schema), defaultValues: blank });

  const submit = handleSubmit(async (v) => {
    setServerError(null);
    const input: BinInput = { code: v.code.trim() };
    (["zone", "aisle", "rack", "level", "position", "binType"] as const).forEach((k) => { if (v[k].trim()) input[k] = v[k].trim(); });
    try {
      await create.mutateAsync(input);
      reset(blank);
    } catch (e) {
      setServerError((e as { response?: { data?: { message?: string } } })?.response?.data?.message ?? "Could not create the bin");
    }
  });

  return (
    <Dialog open={open} onClose={onClose} fullWidth maxWidth="md">
      <DialogTitle>Bins in {warehouse.code} – {warehouse.name}</DialogTitle>
      <DialogContent>
        <TableContainer component={Paper} sx={{ mb: 3 }}>
          <Table size="small">
            <TableHead><TableRow><TableCell>Code</TableCell><TableCell>Zone</TableCell><TableCell>Aisle</TableCell><TableCell>Rack</TableCell><TableCell>Level</TableCell><TableCell>Position</TableCell><TableCell>Type</TableCell></TableRow></TableHead>
            <TableBody>
              {(bins.data ?? []).map((b) => (
                <TableRow key={b.id}>
                  <TableCell>{b.code}</TableCell><TableCell>{b.zone ?? ""}</TableCell><TableCell>{b.aisle ?? ""}</TableCell><TableCell>{b.rack ?? ""}</TableCell>
                  <TableCell>{b.level ?? ""}</TableCell><TableCell>{b.position ?? ""}</TableCell><TableCell>{b.binType ?? ""}</TableCell>
                </TableRow>
              ))}
              {bins.data?.length === 0 && <TableRow><TableCell colSpan={7}>No bins yet.</TableCell></TableRow>}
            </TableBody>
          </Table>
        </TableContainer>
        {canManage && (
          <form onSubmit={submit} noValidate>
            <Typography variant="subtitle1" gutterBottom>New bin</Typography>
            {serverError && <Alert severity="error" sx={{ mb: 2 }}>{serverError}</Alert>}
            <Stack direction={{ xs: "column", md: "row" }} spacing={2} sx={{ flexWrap: "wrap", rowGap: 2 }}>
              <TextField label="Code" {...register("code")} error={!!errors.code} helperText={errors.code?.message} />
              <TextField label="Zone" {...register("zone")} error={!!errors.zone} helperText={errors.zone?.message} />
              <TextField label="Aisle" {...register("aisle")} error={!!errors.aisle} helperText={errors.aisle?.message} />
              <TextField label="Rack" {...register("rack")} error={!!errors.rack} helperText={errors.rack?.message} />
              <TextField label="Level" {...register("level")} error={!!errors.level} helperText={errors.level?.message} />
              <TextField label="Position" {...register("position")} error={!!errors.position} helperText={errors.position?.message} />
              <TextField label="Type" {...register("binType")} error={!!errors.binType} helperText={errors.binType?.message} />
            </Stack>
            <Button type="submit" variant="contained" sx={{ mt: 2 }} disabled={create.isPending}>Add bin</Button>
          </form>
        )}
      </DialogContent>
      <DialogActions><Button onClick={onClose}>Close</Button></DialogActions>
    </Dialog>
  );
}
