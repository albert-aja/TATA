import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { Alert, MenuItem, Paper, Stack, Table, TableBody, TableCell, TableContainer, TableHead, TableRow, TextField, Typography } from "@mui/material";
import { orgApi } from "../org/api";
import { useAssignWorkstation, useWorkstations } from "./hooks";
import type { RoutingVersion } from "./types";

const message = (e: unknown) => (e as { response?: { data?: { message?: string } } } | null)?.response?.data?.message ?? "Could not save the assignment";

/** Per-factory workstation assignment for the operations of the approved version. Only picks a matching, active workstation. */
export default function AssignmentPanel({ routingId, version, canAssign }: { routingId: string; version: RoutingVersion; canAssign: boolean }) {
  const factories = useQuery({ queryKey: ["factories"], queryFn: orgApi.factories });
  const [factoryId, setFactoryId] = useState("");
  const [error, setError] = useState<string | null>(null);
  const workstations = useWorkstations(factoryId);
  const assign = useAssignWorkstation(routingId, version.versionNo);

  const change = async (seq: number, workstationId: string) => {
    setError(null);
    try {
      await assign.mutateAsync({ seq, factoryId, workstationId: workstationId === "" ? null : workstationId });
    } catch (e) {
      setError(message(e));
    }
  };

  return (
    <Paper sx={{ p: 2, mt: 3 }} aria-label="Workstation assignment">
      <Typography variant="subtitle1" gutterBottom>Workstation assignment</Typography>
      <TextField select size="small" label="Factory" value={factoryId} onChange={(e) => { setFactoryId(e.target.value); setError(null); }} sx={{ minWidth: 260, mb: 2 }}>
        {(factories.data ?? []).map((f) => <MenuItem key={f.id} value={f.id}>{f.code} – {f.name}</MenuItem>)}
      </TextField>
      {error && <Alert severity="error" sx={{ mb: 2 }}>{error}</Alert>}
      {factoryId && (
        <TableContainer>
          <Table size="small">
            <TableHead><TableRow><TableCell>Operation</TableCell><TableCell>Needs</TableCell><TableCell>Workstation</TableCell></TableRow></TableHead>
            <TableBody>
              {version.operations.map((o) => {
                const current = o.assignments.find((a) => a.factoryId === factoryId);
                const options = (workstations.data ?? []).filter((w) => w.active && w.type?.toUpperCase() === o.workstationType.toUpperCase());
                return (
                  <TableRow key={o.seq}>
                    <TableCell>{o.seq} – {o.name}</TableCell>
                    <TableCell>{o.workstationType}</TableCell>
                    <TableCell>
                      {canAssign ? (
                        <TextField select size="small" label={`Workstation for operation ${o.seq}`} value={current?.workstationId ?? ""} sx={{ minWidth: 220 }}
                          onChange={(e) => void change(o.seq, e.target.value)}>
                          <MenuItem value="">Not assigned</MenuItem>
                          {options.map((w) => <MenuItem key={w.id} value={w.id}>{w.code} – {w.name}</MenuItem>)}
                          {current && !options.some((w) => w.id === current.workstationId) && <MenuItem value={current.workstationId}>{current.workstationCode ?? current.workstationId}</MenuItem>}
                        </TextField>
                      ) : (
                        <Stack direction="row">{current?.workstationCode ?? "Not assigned"}</Stack>
                      )}
                    </TableCell>
                  </TableRow>
                );
              })}
            </TableBody>
          </Table>
        </TableContainer>
      )}
    </Paper>
  );
}
