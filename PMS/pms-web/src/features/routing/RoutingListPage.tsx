import { useState } from "react";
import { Link as RouterLink, useNavigate } from "react-router-dom";
import { Box, Button, Chip, Link, Paper, Stack, Table, TableBody, TableCell, TableContainer, TableHead, TableRow, TextField, Typography } from "@mui/material";
import { useDebouncedValue } from "../../lib/useDebouncedValue";
import { useAuthStore } from "../../store/authStore";
import { versionColor, versionLabel } from "../bom/statusColor";
import RoutingEditorDialog from "./RoutingEditorDialog";
import { useRoutings } from "./hooks";

export default function RoutingListPage() {
  const canManage = useAuthStore((s) => s.hasOrgWide("ROUTING_MANAGE"));
  const navigate = useNavigate();
  const [search, setSearch] = useState("");
  const [formOpen, setFormOpen] = useState(false);
  const q = useDebouncedValue(search.trim(), 300);
  const list = useRoutings({ q: q || undefined });

  return (
    <Box>
      <Stack direction="row" sx={{ alignItems: "center", justifyContent: "space-between", mb: 2 }}>
        <Typography variant="h5">Routings</Typography>
        {canManage && <Button variant="contained" onClick={() => setFormOpen(true)}>New routing</Button>}
      </Stack>
      <TextField label="Search" size="small" value={search} onChange={(e) => setSearch(e.target.value)} sx={{ mb: 2, minWidth: 260 }} />
      <TableContainer component={Paper}>
        <Table size="small">
          <TableHead>
            <TableRow><TableCell>Product</TableCell><TableCell>Name</TableCell><TableCell>Approved version</TableCell><TableCell>In progress</TableCell></TableRow>
          </TableHead>
          <TableBody>
            {(list.data ?? []).map((r) => (
              <TableRow key={r.id} hover>
                <TableCell><Link component={RouterLink} to={`/routing/${r.id}`}>{r.itemCode}</Link></TableCell>
                <TableCell>{r.itemName}</TableCell>
                <TableCell>{r.currentVersionNo !== null ? `v${r.currentVersionNo}` : "None"}</TableCell>
                <TableCell>
                  {r.openVersionNo !== null && r.openVersionStatus
                    ? <Chip size="small" color={versionColor(r.openVersionStatus)} label={`v${r.openVersionNo} ${versionLabel(r.openVersionStatus)}`} />
                    : "–"}
                </TableCell>
              </TableRow>
            ))}
            {list.data?.length === 0 && <TableRow><TableCell colSpan={4}>No routings to show.</TableCell></TableRow>}
          </TableBody>
        </Table>
      </TableContainer>
      {canManage && formOpen && <RoutingEditorDialog open onClose={() => setFormOpen(false)} onCreated={(id) => void navigate(`/routing/${id}`)} />}
    </Box>
  );
}
