import { useState } from "react";
import { Box, Button, Chip, IconButton, MenuItem, Paper, Stack, Table, TableBody, TableCell, TableContainer, TableHead, TableRow, TextField, Typography } from "@mui/material";
import EditIcon from "@mui/icons-material/Edit";
import { useAuthStore } from "../../store/authStore";
import SupplierFormDialog from "./SupplierFormDialog";
import { useSetSupplierActive, useSuppliers } from "./hooks";
import type { Supplier } from "./types";

export default function SupplierListPage() {
  const canManage = useAuthStore((s) => s.hasOrgWide("PROC_MANAGE"));
  const [filter, setFilter] = useState<"all" | "active" | "inactive">("all");
  const suppliers = useSuppliers(filter === "all" ? undefined : filter === "active");
  const setActive = useSetSupplierActive();
  const [formOpen, setFormOpen] = useState(false);
  const [editing, setEditing] = useState<Supplier | undefined>();

  return (
    <Box>
      <Stack direction="row" sx={{ alignItems: "center", justifyContent: "space-between", mb: 2 }}>
        <Typography variant="h5">Suppliers</Typography>
        {canManage && <Button variant="contained" onClick={() => { setEditing(undefined); setFormOpen(true); }}>New supplier</Button>}
      </Stack>
      <TextField select size="small" label="Status" value={filter} sx={{ minWidth: 180, mb: 2 }} onChange={(e) => setFilter(e.target.value as typeof filter)}>
        <MenuItem value="all">All</MenuItem>
        <MenuItem value="active">Active</MenuItem>
        <MenuItem value="inactive">Inactive</MenuItem>
      </TextField>
      <TableContainer component={Paper}>
        <Table size="small">
          <TableHead><TableRow><TableCell>Code</TableCell><TableCell>Name</TableCell><TableCell>Contact</TableCell><TableCell>Payment terms</TableCell><TableCell>Status</TableCell>{canManage && <TableCell />}</TableRow></TableHead>
          <TableBody>
            {(suppliers.data ?? []).map((s) => (
              <TableRow key={s.id} hover>
                <TableCell>{s.code}</TableCell><TableCell>{s.name}</TableCell><TableCell>{s.contact ?? ""}</TableCell><TableCell>{s.paymentTerms ?? ""}</TableCell>
                <TableCell><Chip size="small" color={s.active ? "success" : "default"} label={s.active ? "Active" : "Inactive"} /></TableCell>
                {canManage && (
                  <TableCell align="right">
                    <IconButton aria-label={`Edit ${s.code}`} size="small" onClick={() => { setEditing(s); setFormOpen(true); }}><EditIcon fontSize="small" /></IconButton>
                    <Button size="small" aria-label={`${s.active ? "Deactivate" : "Activate"} ${s.code}`} onClick={() => setActive.mutate({ id: s.id, active: !s.active })}>
                      {s.active ? "Deactivate" : "Activate"}
                    </Button>
                  </TableCell>
                )}
              </TableRow>
            ))}
            {suppliers.data?.length === 0 && <TableRow><TableCell colSpan={6}>No suppliers to show.</TableCell></TableRow>}
          </TableBody>
        </Table>
      </TableContainer>
      {canManage && formOpen && <SupplierFormDialog key={editing?.id ?? "new"} open onClose={() => setFormOpen(false)} supplier={editing} />}
    </Box>
  );
}
