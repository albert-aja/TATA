import { useQuery } from "@tanstack/react-query";
import { Chip, Paper, Stack, Table, TableBody, TableCell, TableContainer, TableHead, TableRow, Typography } from "@mui/material";
import { rolesApi } from "./api";

export default function RolesPage() {
  const roles = useQuery({ queryKey: ["roles"], queryFn: rolesApi.list });
  return (
    <>
      <Typography variant="h5" gutterBottom>Roles &amp; permissions</Typography>
      <Typography color="text.secondary" sx={{ mb: 2 }}>Roles are bundles of permissions. Where a person may use a role is set by their scope grants on the Staff page.</Typography>
      <TableContainer component={Paper}>
        <Table size="small">
          <TableHead><TableRow><TableCell>Role</TableCell><TableCell>Name</TableCell><TableCell>Permissions</TableCell></TableRow></TableHead>
          <TableBody>
            {(roles.data ?? []).map((r) => (
              <TableRow key={r.id}>
                <TableCell>{r.code}</TableCell>
                <TableCell>{r.name}</TableCell>
                <TableCell><Stack direction="row" sx={{ gap: 0.5, flexWrap: "wrap" }}>{r.permissions.map((p) => <Chip key={p} size="small" label={p} />)}</Stack></TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      </TableContainer>
    </>
  );
}
