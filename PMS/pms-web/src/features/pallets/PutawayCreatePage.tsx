import { useRef, useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { Link as RouterLink, useNavigate, useSearchParams } from "react-router-dom";
import { Alert, Box, Button, Link, MenuItem, Stack, TextField, Typography } from "@mui/material";
import PageSkeleton from "../../components/PageSkeleton";
import { orgApi } from "../org/api";
import { palletsApi } from "./api";
import { useCreatePutaway } from "./hooks";
import { apiMessage, qtyText } from "./util";

export default function PutawayCreatePage() {
  const navigate = useNavigate();
  const [params] = useSearchParams();
  const palletId = params.get("palletId") ?? "";
  const pallet = useQuery({ queryKey: ["pallet", palletId], queryFn: () => palletsApi.pallet(palletId), enabled: !!palletId });
  const warehouseId = pallet.data?.warehouseId;
  const bins = useQuery({ queryKey: ["bins", warehouseId], queryFn: () => orgApi.bins(warehouseId!), enabled: !!warehouseId });
  const create = useCreatePutaway();
  const [toBinId, setToBinId] = useState("");
  const [binError, setBinError] = useState(false);
  const [serverError, setServerError] = useState<string | null>(null);
  // One key per attempt: a retry after a lost answer returns the same task instead of a second one.
  const key = useRef(crypto.randomUUID());

  if (!palletId) return <Alert severity="info">Open a pallet and choose “Put away” to create a task.</Alert>;
  if (pallet.isLoading) return <PageSkeleton />;
  if (pallet.isError) return <Alert severity="warning">The pallet could not be loaded, or you have no access to it.</Alert>;
  const p = pallet.data!;

  const submit = async () => {
    if (!toBinId) {
      setBinError(true);
      return;
    }
    setBinError(false);
    setServerError(null);
    try {
      const task = await create.mutateAsync({ palletId, toBinId, key: key.current });
      key.current = crypto.randomUUID();
      void navigate(`/warehouse/putaway/${task.id}`);
    } catch (e) {
      setServerError(apiMessage(e, "Could not create the putaway task"));
    }
  };

  return (
    <Box>
      <Link component={RouterLink} to={`/warehouse/pallets/${p.id}`}>← Pallet</Link>
      <Typography variant="h5" sx={{ my: 1 }}>New putaway task</Typography>
      <Typography color="text.secondary" sx={{ mb: 2 }}>
        Pallet <b>{p.code}</b> carries: {p.contents.map((c) => `${c.itemCode} ${qtyText(c.qty)} ${c.uom}`).join(", ") || "nothing"}
      </Typography>
      <Stack spacing={2} sx={{ maxWidth: 420 }}>
        {serverError && <Alert severity="error">{serverError}</Alert>}
        <TextField select label="Target bin" value={toBinId} onChange={(e) => setToBinId(e.target.value)} error={binError} helperText={binError ? "Select a target bin" : undefined}>
          {(bins.data ?? []).filter((b) => b.id !== p.binId).map((b) => <MenuItem key={b.id} value={b.id}>{b.code}</MenuItem>)}
        </TextField>
        <Box><Button variant="contained" onClick={() => void submit()} disabled={create.isPending}>Create task</Button></Box>
      </Stack>
    </Box>
  );
}
