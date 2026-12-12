import { useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import {
  Alert, Box, Button, Checkbox, Chip, FormControlLabel, MenuItem, Paper, Stack,
  Table, TableBody, TableCell, TableContainer, TableHead, TableRow, TextField, Typography,
} from "@mui/material";
import { useAuthStore } from "../../store/authStore";
import { orgApi } from "../org/api";
import { shiftsApi } from "../shifts/api";
import { downtimeApi } from "./api";

const errorMessage = (e: unknown) =>
  (e as { response?: { data?: { message?: string } } } | null)?.response?.data?.message ?? "The action failed";

export default function DowntimePage() {
  const canRecord = useAuthStore((s) => s.hasPermission("DOWNTIME_RECORD"));
  const canManage = useAuthStore((s) => s.hasPermission("DOWNTIME_MANAGE"));
  const qc = useQueryClient();

  const [factoryId, setFactoryId] = useState("");
  const [openOnly, setOpenOnly] = useState(false);
  const [wsId, setWsId] = useState("");
  const [categoryCode, setCategoryCode] = useState("");
  const [reason, setReason] = useState("");

  const [newCatCode, setNewCatCode] = useState("");
  const [newCatName, setNewCatName] = useState("");
  const [newCatPlanned, setNewCatPlanned] = useState(false);
  const [banner, setBanner] = useState<string | null>(null);

  const factories = useQuery({ queryKey: ["factories"], queryFn: orgApi.factories });
  const workstations = useQuery({
    queryKey: ["workstations", factoryId],
    queryFn: () => shiftsApi.workstations({ factoryId: factoryId || undefined, active: true }),
  });
  const categories = useQuery({
    queryKey: ["downtime-categories"],
    queryFn: () => downtimeApi.categories(),
  });
  const events = useQuery({
    queryKey: ["downtime-events", factoryId, openOnly],
    queryFn: () => downtimeApi.events({ factoryId: factoryId || undefined, openOnly: openOnly || undefined }),
  });

  const activeCategories = (categories.data ?? []).filter((c) => c.active);
  const selectedWs = wsId || workstations.data?.[0]?.id || "";
  const selectedCat = categoryCode || activeCategories[0]?.code || "";

  const refresh = () => {
    void qc.invalidateQueries({ queryKey: ["downtime-events"] });
    void qc.invalidateQueries({ queryKey: ["downtime-categories"] });
  };

  const start = useMutation({
    mutationFn: () =>
      downtimeApi.start(crypto.randomUUID(), {
        workstationId: selectedWs,
        categoryCode: selectedCat,
        reason: reason.trim() || undefined,
      }),
    onSuccess: () => {
      setBanner(null);
      setReason("");
      refresh();
    },
    onError: (e) => setBanner(errorMessage(e)),
  });

  const stop = useMutation({
    mutationFn: (id: string) => downtimeApi.stop(id, crypto.randomUUID(), {}),
    onSuccess: () => {
      setBanner(null);
      refresh();
    },
    onError: (e) => setBanner(errorMessage(e)),
  });

  const createCategory = useMutation({
    mutationFn: () =>
      downtimeApi.createCategory({
        code: newCatCode.trim(),
        name: newCatName.trim(),
        planned: newCatPlanned,
      }),
    onSuccess: () => {
      setBanner(null);
      setNewCatCode("");
      setNewCatName("");
      refresh();
    },
    onError: (e) => setBanner(errorMessage(e)),
  });

  return (
    <Box>
      <Stack direction={{ xs: "column", md: "row" }} sx={{ alignItems: { md: "center" }, justifyContent: "space-between", mb: 2 }} spacing={2}>
        <Typography variant="h5">Downtime log</Typography>
        <Stack direction="row" spacing={2} sx={{ alignItems: "center" }}>
          <FormControlLabel control={<Checkbox checked={openOnly} onChange={(e) => setOpenOnly(e.target.checked)} />} label="Open only" />
          <TextField select size="small" label="Factory" value={factoryId} sx={{ minWidth: 200 }} onChange={(e) => setFactoryId(e.target.value)}>
            <MenuItem value="">All factories</MenuItem>
            {(factories.data ?? []).map((f) => <MenuItem key={f.id} value={f.id}>{f.code} – {f.name}</MenuItem>)}
          </TextField>
        </Stack>
      </Stack>

      {banner && <Alert severity="error" sx={{ mb: 2 }} onClose={() => setBanner(null)}>{banner}</Alert>}

      {canRecord && (
        <Paper sx={{ p: 2, mb: 3 }}>
          <Typography variant="subtitle1" sx={{ mb: 1.5 }}>Record downtime</Typography>
          <Stack direction={{ xs: "column", md: "row" }} spacing={1.5} sx={{ alignItems: { md: "center" } }}>
            <TextField select size="small" label="Workstation" value={selectedWs} onChange={(e) => setWsId(e.target.value)} sx={{ minWidth: 200 }}>
              {(workstations.data ?? []).map((w) => <MenuItem key={w.id} value={w.id}>{w.code} – {w.name}</MenuItem>)}
            </TextField>
            <TextField select size="small" label="Category" value={selectedCat} onChange={(e) => setCategoryCode(e.target.value)} sx={{ minWidth: 200 }}>
              {activeCategories.map((c) => <MenuItem key={c.id} value={c.code}>{c.code} – {c.name}</MenuItem>)}
            </TextField>
            <TextField size="small" label="Reason" value={reason} onChange={(e) => setReason(e.target.value)} sx={{ minWidth: 240 }} />
            <Button variant="contained" disabled={!selectedWs || !selectedCat || start.isPending} onClick={() => start.mutate()}>
              Start downtime
            </Button>
          </Stack>
        </Paper>
      )}

      <TableContainer component={Paper} sx={{ mb: 3 }}>
        <Table size="small">
          <TableHead>
            <TableRow>
              <TableCell>Workstation</TableCell><TableCell>Category</TableCell><TableCell>Work order</TableCell>
              <TableCell>Reason</TableCell><TableCell>Started</TableCell><TableCell>Duration</TableCell>{canRecord && <TableCell align="right">Actions</TableCell>}
            </TableRow>
          </TableHead>
          <TableBody>
            {(events.data ?? []).map((ev) => (
              <TableRow key={ev.id}>
                <TableCell>{ev.workstationCode}</TableCell>
                <TableCell><Chip size="small" label={ev.categoryCode} color={ev.planned ? "info" : "warning"} /></TableCell>
                <TableCell>{ev.woNo ?? "–"}</TableCell>
                <TableCell>{ev.reason ?? "–"}</TableCell>
                <TableCell>{new Date(ev.startedAt).toLocaleString()}</TableCell>
                <TableCell>{ev.endedAt ? `${ev.durationSeconds ?? 0}s` : "Open"}</TableCell>
                {canRecord && (
                  <TableCell align="right">
                    {!ev.endedAt && <Button size="small" variant="outlined" onClick={() => stop.mutate(ev.id)}>Stop</Button>}
                  </TableCell>
                )}
              </TableRow>
            ))}
            {events.data?.length === 0 && <TableRow><TableCell colSpan={canRecord ? 7 : 6}>No downtime events.</TableCell></TableRow>}
          </TableBody>
        </Table>
      </TableContainer>

      <Typography variant="h6" sx={{ mb: 1 }}>Reason categories</Typography>
      {canManage && (
        <Paper sx={{ p: 2, mb: 2 }}>
          <Stack direction={{ xs: "column", md: "row" }} spacing={1.5} sx={{ alignItems: { md: "center" } }}>
            <TextField size="small" label="Category code" value={newCatCode} onChange={(e) => setNewCatCode(e.target.value)} />
            <TextField size="small" label="Category name" value={newCatName} onChange={(e) => setNewCatName(e.target.value)} />
            <FormControlLabel control={<Checkbox checked={newCatPlanned} onChange={(e) => setNewCatPlanned(e.target.checked)} />} label="Planned" />
            <Button variant="outlined" disabled={!newCatCode.trim() || !newCatName.trim() || createCategory.isPending} onClick={() => createCategory.mutate()}>
              Add category
            </Button>
          </Stack>
        </Paper>
      )}
      <TableContainer component={Paper}>
        <Table size="small">
          <TableHead><TableRow><TableCell>Code</TableCell><TableCell>Name</TableCell><TableCell>Type</TableCell><TableCell>Status</TableCell></TableRow></TableHead>
          <TableBody>
            {(categories.data ?? []).map((c) => (
              <TableRow key={c.id}>
                <TableCell>{c.code}</TableCell>
                <TableCell>{c.name}</TableCell>
                <TableCell>{c.planned ? "Planned" : "Unplanned"}</TableCell>
                <TableCell><Chip size="small" label={c.active ? "Active" : "Inactive"} color={c.active ? "success" : "default"} /></TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      </TableContainer>
    </Box>
  );
}
