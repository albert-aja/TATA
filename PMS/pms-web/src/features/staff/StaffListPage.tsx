import { useState } from "react";
import { Box, Button, Chip, Paper, Stack, Table, TableBody, TableCell, TableContainer, TableHead, TableRow, Typography } from "@mui/material";
import { useAuthStore } from "../../store/authStore";
import { useSetStaffActive, useStaff } from "./hooks";
import StaffFormDialog from "./StaffFormDialog";
import StaffGrantsDialog from "./StaffGrantsDialog";
import type { StaffMember } from "./types";

export default function StaffListPage() {
  const staff = useStaff();
  const me = useAuthStore((s) => s.profile?.id);
  const canManage = useAuthStore((s) => s.hasPermission("STAFF_MANAGE"));
  const setActive = useSetStaffActive();
  const [formOpen, setFormOpen] = useState(false);
  const [grantsFor, setGrantsFor] = useState<StaffMember | null>(null);

  return (
    <Box>
      <Stack direction="row" sx={{ alignItems: "center", justifyContent: "space-between", mb: 2 }}>
        <Typography variant="h5">Staff</Typography>
        {canManage && <Button variant="contained" onClick={() => setFormOpen(true)}>New staff</Button>}
      </Stack>
      <TableContainer component={Paper}>
        <Table size="small">
          <TableHead><TableRow><TableCell>Name</TableCell><TableCell>Email</TableCell><TableCell>Status</TableCell><TableCell align="right">Actions</TableCell></TableRow></TableHead>
          <TableBody>
            {(staff.data ?? []).map((s) => (
              <TableRow key={s.id} hover>
                <TableCell>{s.fullName}</TableCell>
                <TableCell>{s.email ?? ""}</TableCell>
                <TableCell><Chip size="small" label={s.status === "ACTIVE" ? "Active" : "Inactive"} color={s.status === "ACTIVE" ? "success" : "default"} /></TableCell>
                <TableCell align="right">
                  <Button size="small" onClick={() => setGrantsFor(s)}>Grants</Button>
                  {canManage && s.status === "ACTIVE" && (
                    <Button size="small" color="error" disabled={s.id === me} onClick={() => setActive.mutate({ id: s.id, active: false })}>Deactivate</Button>
                  )}
                  {canManage && s.status === "INACTIVE" && (
                    <Button size="small" onClick={() => setActive.mutate({ id: s.id, active: true })}>Activate</Button>
                  )}
                </TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      </TableContainer>
      {canManage && <StaffFormDialog open={formOpen} onClose={() => setFormOpen(false)} />}
      {grantsFor && <StaffGrantsDialog staff={grantsFor} open onClose={() => setGrantsFor(null)} />}
    </Box>
  );
}
