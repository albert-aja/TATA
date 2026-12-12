import { useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import {
  Alert, Box, Button, Checkbox, Chip, FormControlLabel, MenuItem, Paper, Stack,
  Table, TableBody, TableCell, TableContainer, TableHead, TableRow, TextField, Typography,
} from "@mui/material";
import { useAuthStore } from "../../store/authStore";
import { orgApi } from "../org/api";
import { shiftsApi } from "./api";

const errorMessage = (e: unknown) =>
  (e as { response?: { data?: { message?: string } } } | null)?.response?.data?.message ?? "The action failed";

export default function ShiftsPage() {
  const canManage = useAuthStore((s) => s.hasPermission("SHIFT_MANAGE"));
  const qc = useQueryClient();

  const [factoryFilter, setFactoryFilter] = useState("");
  const [shiftCode, setShiftCode] = useState("");
  const [shiftName, setShiftName] = useState("");
  const [startTime, setStartTime] = useState("06:00:00");
  const [endTime, setEndTime] = useState("14:00:00");
  const [breakMinutes, setBreakMinutes] = useState("30");
  const [crossesMidnight, setCrossesMidnight] = useState(false);

  const [calDate, setCalDate] = useState("2026-12-12");
  const [calShiftId, setCalShiftId] = useState("");
  const [calWorking, setCalWorking] = useState(true);
  const [calNote, setCalNote] = useState("");

  const [assignWsId, setAssignWsId] = useState("");
  const [assignShiftId, setAssignShiftId] = useState("");
  const [effectiveFrom, setEffectiveFrom] = useState("2026-12-12");
  const [banner, setBanner] = useState<string | null>(null);

  const factories = useQuery({ queryKey: ["factories"], queryFn: orgApi.factories });
  const effectiveFactoryId = factoryFilter || factories.data?.[0]?.id || "";

  const shifts = useQuery({
    queryKey: ["shifts", factoryFilter],
    queryFn: () => shiftsApi.list({ factoryId: factoryFilter || undefined }),
  });
  const workstations = useQuery({
    queryKey: ["workstations", factoryFilter],
    queryFn: () => shiftsApi.workstations({ factoryId: factoryFilter || undefined, active: true }),
  });
  const calendar = useQuery({
    queryKey: ["shift-calendar", factoryFilter],
    queryFn: () => shiftsApi.calendar({ factoryId: factoryFilter || undefined }),
  });
  const assignments = useQuery({
    queryKey: ["workstation-shifts", factoryFilter],
    queryFn: () => shiftsApi.workstationShifts({ factoryId: factoryFilter || undefined }),
  });

  const refresh = () => {
    void qc.invalidateQueries({ queryKey: ["shifts"] });
    void qc.invalidateQueries({ queryKey: ["shift-calendar"] });
    void qc.invalidateQueries({ queryKey: ["workstation-shifts"] });
  };

  const createShift = useMutation({
    mutationFn: () =>
      shiftsApi.create({
        factoryId: effectiveFactoryId,
        code: shiftCode.trim(),
        name: shiftName.trim(),
        startTime,
        endTime,
        breakMinutes: Number(breakMinutes || 0),
        crossesMidnight,
      }),
    onSuccess: () => {
      setBanner(null);
      setShiftCode("");
      setShiftName("");
      refresh();
    },
    onError: (e) => setBanner(errorMessage(e)),
  });

  const upsertCalendar = useMutation({
    mutationFn: () =>
      shiftsApi.upsertCalendar({
        factoryId: effectiveFactoryId,
        shiftDate: calDate,
        shiftId: calShiftId || shifts.data?.[0]?.id || "",
        isWorking: calWorking,
        note: calNote.trim() || undefined,
      }),
    onSuccess: () => {
      setBanner(null);
      setCalNote("");
      refresh();
    },
    onError: (e) => setBanner(errorMessage(e)),
  });

  const assignShift = useMutation({
    mutationFn: () =>
      shiftsApi.assignWorkstationShift({
        workstationId: assignWsId || workstations.data?.[0]?.id || "",
        shiftId: assignShiftId || shifts.data?.[0]?.id || "",
        effectiveFrom,
      }),
    onSuccess: () => {
      setBanner(null);
      refresh();
    },
    onError: (e) => setBanner(errorMessage(e)),
  });

  const deactivate = useMutation({
    mutationFn: (id: string) => shiftsApi.deactivateWorkstationShift(id),
    onSuccess: () => {
      setBanner(null);
      refresh();
    },
    onError: (e) => setBanner(errorMessage(e)),
  });

  const factoryCode = (id: string) => factories.data?.find((f) => f.id === id)?.code ?? id.slice(0, 8);

  return (
    <Box>
      <Stack direction={{ xs: "column", md: "row" }} sx={{ alignItems: { md: "center" }, justifyContent: "space-between", mb: 2 }} spacing={2}>
        <Typography variant="h5">Shifts &amp; schedules</Typography>
        <TextField select size="small" label="Factory" value={factoryFilter} sx={{ minWidth: 220 }} onChange={(e) => setFactoryFilter(e.target.value)}>
          <MenuItem value="">All factories</MenuItem>
          {(factories.data ?? []).map((f) => <MenuItem key={f.id} value={f.id}>{f.code} – {f.name}</MenuItem>)}
        </TextField>
      </Stack>

      {banner && <Alert severity="error" sx={{ mb: 2 }} onClose={() => setBanner(null)}>{banner}</Alert>}

      {canManage && (
        <Paper sx={{ p: 2, mb: 3 }}>
          <Typography variant="subtitle1" sx={{ mb: 1.5 }}>Define factory shift</Typography>
          <Stack direction={{ xs: "column", md: "row" }} spacing={1.5} sx={{ alignItems: { md: "center" }, flexWrap: "wrap" }}>
            <TextField size="small" label="Shift code" value={shiftCode} onChange={(e) => setShiftCode(e.target.value)} />
            <TextField size="small" label="Shift name" value={shiftName} onChange={(e) => setShiftName(e.target.value)} />
            <TextField size="small" label="Start (HH:MM:SS)" value={startTime} onChange={(e) => setStartTime(e.target.value)} sx={{ width: 140 }} />
            <TextField size="small" label="End (HH:MM:SS)" value={endTime} onChange={(e) => setEndTime(e.target.value)} sx={{ width: 140 }} />
            <TextField size="small" label="Break (min)" type="number" value={breakMinutes} onChange={(e) => setBreakMinutes(e.target.value)} sx={{ width: 110 }} />
            <FormControlLabel control={<Checkbox checked={crossesMidnight} onChange={(e) => setCrossesMidnight(e.target.checked)} />} label="Crosses midnight" />
            <Button variant="contained" disabled={!effectiveFactoryId || !shiftCode.trim() || !shiftName.trim() || createShift.isPending} onClick={() => createShift.mutate()}>
              Add shift
            </Button>
          </Stack>
        </Paper>
      )}

      <Typography variant="h6" sx={{ mb: 1 }}>Shift definitions</Typography>
      <TableContainer component={Paper} sx={{ mb: 3 }}>
        <Table size="small">
          <TableHead>
            <TableRow>
              <TableCell>Factory</TableCell><TableCell>Code</TableCell><TableCell>Name</TableCell><TableCell>Window</TableCell><TableCell align="right">Break (min)</TableCell><TableCell>Status</TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {(shifts.data ?? []).map((s) => (
              <TableRow key={s.id}>
                <TableCell>{factoryCode(s.factoryId)}</TableCell>
                <TableCell>{s.code}</TableCell>
                <TableCell>{s.name}</TableCell>
                <TableCell>{s.startTime} – {s.endTime}{s.crossesMidnight ? " (+1d)" : ""}</TableCell>
                <TableCell align="right">{s.breakMinutes}</TableCell>
                <TableCell><Chip size="small" label={s.active ? "Active" : "Inactive"} color={s.active ? "success" : "default"} /></TableCell>
              </TableRow>
            ))}
            {shifts.data?.length === 0 && <TableRow><TableCell colSpan={6}>No shifts defined.</TableCell></TableRow>}
          </TableBody>
        </Table>
      </TableContainer>

      <Typography variant="h6" sx={{ mb: 1 }}>Workstation shift assignments</Typography>
      {canManage && (
        <Paper sx={{ p: 2, mb: 2 }}>
          <Stack direction={{ xs: "column", md: "row" }} spacing={1.5} sx={{ alignItems: { md: "center" } }}>
            <TextField select size="small" label="Workstation" value={assignWsId || workstations.data?.[0]?.id || ""} onChange={(e) => setAssignWsId(e.target.value)} sx={{ minWidth: 200 }}>
              {(workstations.data ?? []).map((w) => <MenuItem key={w.id} value={w.id}>{w.code} – {w.name}</MenuItem>)}
            </TextField>
            <TextField select size="small" label="Shift" value={assignShiftId || shifts.data?.[0]?.id || ""} onChange={(e) => setAssignShiftId(e.target.value)} sx={{ minWidth: 180 }}>
              {(shifts.data ?? []).map((s) => <MenuItem key={s.id} value={s.id}>{s.code} – {s.name}</MenuItem>)}
            </TextField>
            <TextField size="small" label="Effective from" type="date" value={effectiveFrom} onChange={(e) => setEffectiveFrom(e.target.value)} slotProps={{ inputLabel: { shrink: true } }} />
            <Button variant="outlined" disabled={!(assignWsId || workstations.data?.[0]?.id) || !(assignShiftId || shifts.data?.[0]?.id) || assignShift.isPending} onClick={() => assignShift.mutate()}>
              Assign
            </Button>
          </Stack>
        </Paper>
      )}
      <TableContainer component={Paper} sx={{ mb: 3 }}>
        <Table size="small">
          <TableHead>
            <TableRow>
              <TableCell>Workstation</TableCell><TableCell>Shift</TableCell><TableCell>Effective</TableCell><TableCell>Status</TableCell>{canManage && <TableCell align="right">Actions</TableCell>}
            </TableRow>
          </TableHead>
          <TableBody>
            {(assignments.data ?? []).map((a) => (
              <TableRow key={a.id}>
                <TableCell>{a.workstationCode} – {a.workstationName}</TableCell>
                <TableCell>{a.shiftCode} – {a.shiftName}</TableCell>
                <TableCell>{a.effectiveFrom}{a.effectiveTo ? ` -> ${a.effectiveTo}` : " -> ongoing"}</TableCell>
                <TableCell><Chip size="small" label={a.active ? "Active" : "Inactive"} color={a.active ? "success" : "default"} /></TableCell>
                {canManage && (
                  <TableCell align="right">
                    {a.active && <Button size="small" onClick={() => deactivate.mutate(a.id)}>Deactivate</Button>}
                  </TableCell>
                )}
              </TableRow>
            ))}
            {assignments.data?.length === 0 && <TableRow><TableCell colSpan={canManage ? 5 : 4}>No workstation assignments.</TableCell></TableRow>}
          </TableBody>
        </Table>
      </TableContainer>

      <Typography variant="h6" sx={{ mb: 1 }}>Shift calendar overrides</Typography>
      {canManage && (
        <Paper sx={{ p: 2, mb: 2 }}>
          <Stack direction={{ xs: "column", md: "row" }} spacing={1.5} sx={{ alignItems: { md: "center" } }}>
            <TextField size="small" label="Date" type="date" value={calDate} onChange={(e) => setCalDate(e.target.value)} slotProps={{ inputLabel: { shrink: true } }} />
            <TextField select size="small" label="Calendar shift" value={calShiftId || shifts.data?.[0]?.id || ""} onChange={(e) => setCalShiftId(e.target.value)} sx={{ minWidth: 180 }}>
              {(shifts.data ?? []).map((s) => <MenuItem key={s.id} value={s.id}>{s.code} – {s.name}</MenuItem>)}
            </TextField>
            <FormControlLabel control={<Checkbox checked={calWorking} onChange={(e) => setCalWorking(e.target.checked)} />} label="Working day" />
            <TextField size="small" label="Note" value={calNote} onChange={(e) => setCalNote(e.target.value)} />
            <Button variant="outlined" disabled={!effectiveFactoryId || !(calShiftId || shifts.data?.[0]?.id) || upsertCalendar.isPending} onClick={() => upsertCalendar.mutate()}>
              Save calendar
            </Button>
          </Stack>
        </Paper>
      )}
      <TableContainer component={Paper}>
        <Table size="small">
          <TableHead>
            <TableRow><TableCell>Date</TableCell><TableCell>Shift</TableCell><TableCell>Working</TableCell><TableCell>Note</TableCell></TableRow>
          </TableHead>
          <TableBody>
            {(calendar.data ?? []).map((c) => (
              <TableRow key={c.id}>
                <TableCell>{c.shiftDate}</TableCell>
                <TableCell>{c.shiftCode} – {c.shiftName}</TableCell>
                <TableCell><Chip size="small" label={c.working ? "Working" : "Off"} color={c.working ? "success" : "warning"} /></TableCell>
                <TableCell>{c.note ?? "–"}</TableCell>
              </TableRow>
            ))}
            {calendar.data?.length === 0 && <TableRow><TableCell colSpan={4}>No calendar overrides.</TableCell></TableRow>}
          </TableBody>
        </Table>
      </TableContainer>
    </Box>
  );
}
