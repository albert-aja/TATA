import { useState } from "react";
import { Link as RouterLink, useNavigate } from "react-router-dom";
import { Box, Button, Chip, Link, Paper, Stack, Table, TableBody, TableCell, TableContainer, TableHead, TableRow, TextField, Typography } from "@mui/material";
import { useDebouncedValue } from "../../lib/useDebouncedValue";
import { useAuthStore } from "../../store/authStore";
import BomEditorDialog from "./BomEditorDialog";
import { useBoms } from "./hooks";
import { versionColor, versionLabel } from "./statusColor";

export default function BomListPage() {
  const canManage = useAuthStore((s) => s.hasOrgWide("BOM_MANAGE"));
  const navigate = useNavigate();
  const [search, setSearch] = useState("");
  const [formOpen, setFormOpen] = useState(false);
  const q = useDebouncedValue(search.trim(), 300);
  const list = useBoms({ q: q || undefined });

  return (
    <Box>
      <Stack direction="row" sx={{ alignItems: "center", justifyContent: "space-between", mb: 2 }}>
        <Typography variant="h5">Bills of material</Typography>
        {canManage && <Button variant="contained" onClick={() => setFormOpen(true)}>New BOM</Button>}
      </Stack>
      <TextField label="Search" size="small" value={search} onChange={(e) => setSearch(e.target.value)} sx={{ mb: 2, minWidth: 260 }} />
      <TableContainer component={Paper}>
        <Table size="small">
          <TableHead>
            <TableRow><TableCell>Product</TableCell><TableCell>Name</TableCell><TableCell>Approved version</TableCell><TableCell>In progress</TableCell></TableRow>
          </TableHead>
          <TableBody>
            {(list.data ?? []).map((b) => (
              <TableRow key={b.id} hover>
                <TableCell><Link component={RouterLink} to={`/bom/${b.id}`}>{b.itemCode}</Link></TableCell>
                <TableCell>{b.itemName}</TableCell>
                <TableCell>{b.currentVersionNo !== null ? `v${b.currentVersionNo}` : "None"}</TableCell>
                <TableCell>
                  {b.openVersionNo !== null && b.openVersionStatus
                    ? <Chip size="small" color={versionColor(b.openVersionStatus)} label={`v${b.openVersionNo} ${versionLabel(b.openVersionStatus)}`} />
                    : "–"}
                </TableCell>
              </TableRow>
            ))}
            {list.data?.length === 0 && <TableRow><TableCell colSpan={4}>No bills of material to show.</TableCell></TableRow>}
          </TableBody>
        </Table>
      </TableContainer>
      {canManage && formOpen && <BomEditorDialog open onClose={() => setFormOpen(false)} onCreated={(id) => void navigate(`/bom/${id}`)} />}
    </Box>
  );
}
