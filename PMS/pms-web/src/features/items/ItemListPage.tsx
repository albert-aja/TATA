import { useState } from "react";
import { Link as RouterLink } from "react-router-dom";
import {
  Box, Button, Chip, Link, MenuItem, Paper, Stack, Table, TableBody, TableCell, TableContainer, TableHead, TableRow, TextField, Typography,
} from "@mui/material";
import { useDebouncedValue } from "../../lib/useDebouncedValue";
import { useAuthStore } from "../../store/authStore";
import ItemFormDialog from "./ItemFormDialog";
import { useItems } from "./hooks";
import { ITEM_KINDS, KIND_LABELS, type ItemKind } from "./types";

export default function ItemListPage() {
  const canManage = useAuthStore((s) => s.hasOrgWide("ITEM_MANAGE"));
  const [search, setSearch] = useState("");
  const [kind, setKind] = useState<ItemKind | "">("");
  const q = useDebouncedValue(search.trim(), 300);
  const items = useItems({ q: q || undefined, kind: kind || undefined });
  const [formOpen, setFormOpen] = useState(false);

  return (
    <Box>
      <Stack direction="row" sx={{ alignItems: "center", justifyContent: "space-between", mb: 2 }}>
        <Typography variant="h5">Items</Typography>
        {canManage && <Button variant="contained" onClick={() => setFormOpen(true)}>New item</Button>}
      </Stack>
      <Stack direction={{ xs: "column", md: "row" }} spacing={2} sx={{ mb: 2 }}>
        <TextField label="Search" size="small" value={search} onChange={(e) => setSearch(e.target.value)} sx={{ minWidth: 260 }} />
        <TextField select label="Kind" size="small" value={kind} onChange={(e) => setKind(e.target.value as ItemKind | "")} sx={{ minWidth: 200 }}>
          <MenuItem value="">All kinds</MenuItem>
          {ITEM_KINDS.map((k) => <MenuItem key={k} value={k}>{KIND_LABELS[k]}</MenuItem>)}
        </TextField>
      </Stack>
      <TableContainer component={Paper}>
        <Table size="small">
          <TableHead>
            <TableRow>
              <TableCell>Code</TableCell><TableCell>Name</TableCell><TableCell>Kind</TableCell><TableCell>Base unit</TableCell>
              <TableCell>Tracking</TableCell><TableCell>Status</TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {(items.data ?? []).map((i) => (
              <TableRow key={i.id} hover>
                <TableCell>{i.code}</TableCell>
                <TableCell><Link component={RouterLink} to={`/items/${i.id}`}>{i.name}</Link></TableCell>
                <TableCell>{KIND_LABELS[i.kind]}</TableCell>
                <TableCell>{i.baseUom}</TableCell>
                <TableCell>
                  <Stack direction="row" sx={{ gap: 0.5 }}>
                    {i.isLotTracked && <Chip size="small" label="Lot" />}
                    {i.isSerialTracked && <Chip size="small" label="Serial" />}
                  </Stack>
                </TableCell>
                <TableCell>{i.status === "ACTIVE" ? "Active" : "Inactive"}</TableCell>
              </TableRow>
            ))}
            {items.data?.length === 0 && <TableRow><TableCell colSpan={6}>No items to show.</TableCell></TableRow>}
          </TableBody>
        </Table>
      </TableContainer>
      {canManage && <ItemFormDialog open={formOpen} onClose={() => setFormOpen(false)} />}
    </Box>
  );
}
