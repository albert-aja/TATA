import { useRef, useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { Link as RouterLink, useParams } from "react-router-dom";
import { Alert, Box, Button, Chip, Link, Stack, Typography } from "@mui/material";
import PageSkeleton from "../../components/PageSkeleton";
import { useAuthStore } from "../../store/authStore";
import { orgApi } from "../org/api";
import { usePutawayAction, usePutawayTask, type PutawayAction } from "./hooks";
import { apiMessage, httpStatus, putawayColor, titleCase } from "./util";

export default function PutawayDetailPage() {
  const { id = "" } = useParams();
  const task = usePutawayTask(id);
  const act = usePutawayAction(id);
  const canPutaway = useAuthStore((s) => s.hasPermission("INV_PUTAWAY"));
  const warehouseId = task.data?.warehouseId;
  const bins = useQuery({ queryKey: ["bins", warehouseId], queryFn: () => orgApi.bins(warehouseId!), enabled: !!warehouseId });
  const [error, setError] = useState<string | null>(null);
  // One key per completion attempt: a retry after a lost answer reuses it and the server answers "duplicate" instead of moving stock twice.
  const key = useRef(crypto.randomUUID());

  if (task.isLoading) return <PageSkeleton />;
  if (task.isError) {
    return (
      <Box>
        <Alert severity="warning">{httpStatus(task.error) === 404 ? "Putaway task not found or you have no access to it." : "Could not load the putaway task."}</Alert>
        <Link component={RouterLink} to="/warehouse/putaway">Back to putaway tasks</Link>
      </Box>
    );
  }
  const t = task.data!;
  const binCode = (b: string | null) => (b ? bins.data?.find((x) => x.id === b)?.code ?? b.slice(0, 8) : "no bin");

  const run = async (action: PutawayAction) => {
    setError(null);
    try {
      await act.mutateAsync(action);
      if (action.kind === "complete") key.current = crypto.randomUUID();
    } catch (e) {
      setError(apiMessage(e, "The action failed"));
      void task.refetch(); // someone else may have completed or cancelled it: show the real state
    }
  };

  return (
    <Box>
      <Link component={RouterLink} to="/warehouse/putaway">← Putaway tasks</Link>
      <Stack direction="row" sx={{ alignItems: "center", justifyContent: "space-between", mt: 1, mb: 1, flexWrap: "wrap", rowGap: 1 }}>
        <Stack direction="row" spacing={1} sx={{ alignItems: "center" }}>
          <Typography variant="h5">{t.no}</Typography>
          <Chip color={putawayColor(t.status)} label={titleCase(t.status)} />
        </Stack>
        {canPutaway && t.status === "OPEN" && (
          <Stack direction="row" spacing={1}>
            <Button variant="contained" disabled={act.isPending} onClick={() => void run({ kind: "complete", key: key.current })}>Complete putaway</Button>
            <Button color="error" disabled={act.isPending} onClick={() => void run({ kind: "cancel" })}>Cancel task</Button>
          </Stack>
        )}
      </Stack>
      <Typography color="text.secondary">
        Pallet <Link component={RouterLink} to={`/warehouse/pallets/${t.palletId}`}>{t.palletCode}</Link> · from {binCode(t.fromBinId)} to {binCode(t.toBinId)}
      </Typography>
      {t.doneAt && <Typography color="text.secondary">Moved {t.doneAt.slice(0, 10)}</Typography>}
      {error && <Alert severity="error" sx={{ my: 2 }}>{error}</Alert>}
    </Box>
  );
}
