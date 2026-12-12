import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { Link as RouterLink } from "react-router-dom";
import { Box, Chip, Link, MenuItem, Paper, Table, TableBody, TableCell, TableContainer, TableHead, TableRow, TextField, Typography } from "@mui/material";
import { orgApi } from "../org/api";
import { usePutawayTasks } from "./hooks";
import type { PutawayStatus } from "./types";
import { putawayColor, titleCase } from "./util";

const STATUSES: PutawayStatus[] = ["OPEN", "DONE", "CANCELLED"];

export default function PutawayListPage() {
  const [status, setStatus] = useState<PutawayStatus | "">("");
  const warehouses = useQuery({ queryKey: ["all-warehouses"], queryFn: orgApi.warehouses });
  const list = usePutawayTasks({ status: status || undefined });
  const whCode = (id: string) => warehouses.data?.find((w) => w.id === id)?.code ?? id.slice(0, 8);

  return (
    <Box>
      <Typography variant="h5" sx={{ mb: 2 }}>Putaway tasks</Typography>
      <TextField select size="small" label="Status" value={status} sx={{ minWidth: 180, mb: 2 }} onChange={(e) => setStatus(e.target.value as PutawayStatus | "")}>
        <MenuItem value="">All statuses</MenuItem>
        {STATUSES.map((s) => <MenuItem key={s} value={s}>{titleCase(s)}</MenuItem>)}
      </TextField>
      <TableContainer component={Paper}>
        <Table size="small">
          <TableHead><TableRow><TableCell>Number</TableCell><TableCell>Pallet</TableCell><TableCell>Warehouse</TableCell><TableCell>Status</TableCell><TableCell>Created</TableCell></TableRow></TableHead>
          <TableBody>
            {(list.data ?? []).map((t) => (
              <TableRow key={t.id} hover>
                <TableCell><Link component={RouterLink} to={`/warehouse/putaway/${t.id}`}>{t.no}</Link></TableCell>
                <TableCell>{t.palletCode}</TableCell>
                <TableCell>{whCode(t.warehouseId)}</TableCell>
                <TableCell><Chip size="small" color={putawayColor(t.status)} label={titleCase(t.status)} /></TableCell>
                <TableCell>{t.createdAt.slice(0, 10)}</TableCell>
              </TableRow>
            ))}
            {list.data?.length === 0 && <TableRow><TableCell colSpan={5}>No putaway tasks to show.</TableCell></TableRow>}
          </TableBody>
        </Table>
      </TableContainer>
    </Box>
  );
}
