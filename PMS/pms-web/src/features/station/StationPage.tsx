import { useEffect, useState } from "react";
import { Link as RouterLink } from "react-router-dom";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Alert, Box, Button, Chip, MenuItem, Paper, Stack, TextField, Typography } from "@mui/material";
import { useAuthStore } from "../../store/authStore";
import { downtimeApi } from "../downtime/api";
import { shiftsApi } from "../shifts/api";
import { woApi } from "../wo/api";
import { stationApi } from "./api";

const errorMessage = (e: unknown) =>
  (e as { response?: { data?: { message?: string } } } | null)?.response?.data?.message ?? "The action failed";

/** Kiosk-style single-workstation view mounted outside AppLayout (ADR-022). */
export default function StationPage() {
  const canExecute = useAuthStore((s) => s.hasPermission("WO_EXECUTE"));
  const canDowntime = useAuthStore((s) => s.hasPermission("DOWNTIME_RECORD"));
  const qc = useQueryClient();

  const [selectedWs, setSelectedWs] = useState("");
  const [qty, setQty] = useState("1");
  const [scrapCode, setScrapCode] = useState("PROCESS_DEFECT");
  const [dtCategory, setDtCategory] = useState("");
  const [banner, setBanner] = useState<string | null>(null);
  const [online, setOnline] = useState(() => (typeof navigator === "undefined" ? true : navigator.onLine));

  useEffect(() => {
    const up = () => setOnline(true);
    const down = () => setOnline(false);
    window.addEventListener("online", up);
    window.addEventListener("offline", down);
    return () => {
      window.removeEventListener("online", up);
      window.removeEventListener("offline", down);
    };
  }, []);

  const workstations = useQuery({
    queryKey: ["workstations", "station"],
    queryFn: () => shiftsApi.workstations({ active: true }),
  });
  const wsId = selectedWs || workstations.data?.[0]?.id || "";

  const station = useQuery({
    queryKey: ["station-view", wsId],
    queryFn: () => stationApi.get(wsId),
    enabled: Boolean(wsId),
  });

  const activeWo = station.data?.workOrders[0];
  const woDetail = useQuery({
    queryKey: ["wo", activeWo?.id],
    queryFn: () => woApi.get(activeWo!.id),
    enabled: Boolean(activeWo?.id),
  });

  const refresh = () => {
    void qc.invalidateQueries({ queryKey: ["station-view", wsId] });
    if (activeWo?.id) void qc.invalidateQueries({ queryKey: ["wo", activeWo.id] });
  };

  const runAction = useMutation({
    mutationFn: async (fn: () => Promise<unknown>) => fn(),
    onSuccess: () => {
      setBanner(null);
      refresh();
    },
    onError: (e) => setBanner(errorMessage(e)),
  });

  const selectedCat = dtCategory || station.data?.downtimeCategories[0]?.code || "OTHER";
  const parsedQty = Number(qty);
  const validQty = Number.isFinite(parsedQty) && parsedQty > 0;
  const openDt = station.data?.openDowntime;
  const whId = activeWo?.outputWarehouseId ?? woDetail.data?.outputWarehouseId ?? undefined;
  const firstReqLineNo = woDetail.data?.requirements[0]?.lineNo;

  return (
    <Box sx={{ minHeight: "100vh", bgcolor: "grey.100", p: { xs: 2, md: 4 } }}>
      <Stack direction={{ xs: "column", md: "row" }} spacing={2} sx={{ alignItems: { md: "center" }, justifyContent: "space-between", mb: 3 }}>
        <Stack direction="row" spacing={2} sx={{ alignItems: "center" }}>
          <Typography variant="h4">Station mode</Typography>
          {station.data?.currentShift && (
            <Chip color="primary" label={`Shift: ${station.data.currentShift.code} (${station.data.currentShift.startTime}–${station.data.currentShift.endTime})`} />
          )}
        </Stack>
        <Stack direction="row" spacing={2} sx={{ alignItems: "center" }}>
          <TextField select size="small" label="Workstation" value={wsId} onChange={(e) => setSelectedWs(e.target.value)} sx={{ minWidth: 240, bgcolor: "background.paper" }}>
            {(workstations.data ?? []).map((w) => <MenuItem key={w.id} value={w.id}>{w.code} – {w.name}</MenuItem>)}
          </TextField>
          <Button component={RouterLink} to="/work-orders" variant="outlined">Exit kiosk</Button>
        </Stack>
      </Stack>

      {!online && (
        <Alert severity="warning" sx={{ mb: 2 }}>
          Offline detected: browser kiosk writes require a connection (use pms-mobile for offline queuing).
        </Alert>
      )}
      {banner && <Alert severity="error" sx={{ mb: 2 }} onClose={() => setBanner(null)}>{banner}</Alert>}

      <Stack direction={{ xs: "column", lg: "row" }} spacing={3}>
        <Paper sx={{ p: 3, flex: 2 }}>
          <Typography variant="h6" sx={{ mb: 2 }}>Active work order</Typography>
          {!activeWo ? (
            <Typography color="text.secondary">No active work orders scheduled for this workstation.</Typography>
          ) : (
            <Stack spacing={2}>
              <Stack direction="row" spacing={2} sx={{ alignItems: "center", justifyContent: "space-between" }}>
                <Box>
                  <Typography variant="h5">{activeWo.no}</Typography>
                  <Typography color="text.secondary">{activeWo.itemCode} – {activeWo.itemName}</Typography>
                </Box>
                <Chip label={activeWo.status} color={activeWo.status === "IN_PROGRESS" ? "success" : "default"} />
              </Stack>
              <Typography variant="h6">
                Completed: {activeWo.completedBaseQty} / {activeWo.plannedQty} {activeWo.uom} · Scrap: {activeWo.scrapQty}
              </Typography>
              {canExecute && (
                <>
                  <Stack direction="row" spacing={2}>
                    {activeWo.status === "RELEASED" && (
                      <Button size="large" variant="contained" sx={{ py: 2, px: 4, fontSize: "1.1rem" }}
                        disabled={!online || runAction.isPending}
                        onClick={() => runAction.mutate(() => woApi.start(activeWo.id, crypto.randomUUID()))}>
                        Start WO
                      </Button>
                    )}
                    {activeWo.status === "IN_PROGRESS" && (
                      <Button size="large" variant="contained" color="success" sx={{ py: 2, px: 4, fontSize: "1.1rem" }}
                        disabled={!online || runAction.isPending}
                        onClick={() => runAction.mutate(() => woApi.complete(activeWo.id, crypto.randomUUID()))}>
                        Complete WO
                      </Button>
                    )}
                  </Stack>
                  <Stack direction={{ xs: "column", sm: "row" }} spacing={2}>
                    <TextField label={`Qty (${activeWo.uom})`} type="number" value={qty} onChange={(e) => setQty(e.target.value)} sx={{ width: 160 }} />
                    <TextField label="Scrap reason" value={scrapCode} onChange={(e) => setScrapCode(e.target.value)} sx={{ minWidth: 200 }} />
                  </Stack>
                  <Stack direction="row" spacing={2}>
                    <Button size="large" variant="contained" sx={{ py: 2, flex: 1 }}
                      disabled={!online || !validQty || activeWo.status !== "IN_PROGRESS" || runAction.isPending}
                      onClick={() => runAction.mutate(() => woApi.execute(activeWo.id, "outputs", crypto.randomUUID(), { qty: parsedQty, warehouseId: whId }))}>
                      Record Output
                    </Button>
                    <Button size="large" variant="outlined" color="warning" sx={{ py: 2, flex: 1 }}
                      disabled={!online || !validQty || firstReqLineNo === undefined || activeWo.status !== "IN_PROGRESS" || runAction.isPending}
                      onClick={() => runAction.mutate(() => woApi.execute(activeWo.id, "scraps", crypto.randomUUID(), {
                        lines: [{ lineNo: firstReqLineNo!, qty: parsedQty, reasonCode: scrapCode.trim() || "PROCESS_DEFECT" }],
                      }))}>
                      Record Scrap
                    </Button>
                  </Stack>
                </>
              )}
            </Stack>
          )}
        </Paper>

        <Paper sx={{ p: 3, flex: 1 }}>
          <Typography variant="h6" sx={{ mb: 2 }}>Downtime control</Typography>
          <Stack spacing={2}>
            <Chip
              color={openDt ? "error" : "success"}
              label={openDt ? `DOWN: ${openDt.categoryCode}${openDt.reason ? ` · ${openDt.reason}` : ""}` : "RUNNING"}
            />
            {!openDt && (station.data?.downtimeCategories.length ?? 0) > 0 && (
              <TextField select label="Reason category" value={selectedCat} onChange={(e) => setDtCategory(e.target.value)}>
                {(station.data?.downtimeCategories ?? []).map((c) => <MenuItem key={c.id} value={c.code}>{c.code} – {c.name}</MenuItem>)}
              </TextField>
            )}
            {canDowntime && (
              <Button
                size="large"
                variant="contained"
                color={openDt ? "success" : "error"}
                sx={{ py: 2.5, fontSize: "1.1rem" }}
                disabled={!online || !wsId || runAction.isPending}
                onClick={() =>
                  runAction.mutate(() =>
                    openDt
                      ? downtimeApi.stop(openDt.id, crypto.randomUUID(), {})
                      : downtimeApi.start(crypto.randomUUID(), { workstationId: wsId, categoryCode: selectedCat, woId: activeWo?.id })
                  )
                }
              >
                {openDt ? "Stop Downtime" : "Start Downtime"}
              </Button>
            )}
          </Stack>
        </Paper>
      </Stack>
    </Box>
  );
}
