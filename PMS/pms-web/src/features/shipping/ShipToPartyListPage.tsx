import { useState } from "react";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import {
  Alert, Box, Button, Chip, Dialog, DialogActions, DialogContent, DialogTitle,
  MenuItem, Paper, Stack, Table, TableBody, TableCell, TableContainer,
  TableHead, TableRow, TextField, Typography,
} from "@mui/material";
import { useAuthStore } from "../../store/authStore";
import { shippingApi } from "./api";
import { useShipToParties } from "./hooks";
import type { ShipToParty, ShipToPartyType } from "./types";

const PARTY_TYPES: ShipToPartyType[] = ["CUSTOMER", "STORE", "WAREHOUSE", "OTHER"];
const errMsg = (e: unknown) =>
  (e as { response?: { data?: { message?: string } } } | null)?.response?.data?.message ?? "Operation failed";

export default function ShipToPartyListPage() {
  const canManage = useAuthStore((s) => s.hasOrgWide("SHIP_MANAGE"));
  const qc = useQueryClient();

  const [typeFilter, setTypeFilter] = useState<ShipToPartyType | "">("");
  const [error, setError] = useState<string | null>(null);
  const [dialogOpen, setDialogOpen] = useState(false);
  const [editing, setEditing] = useState<ShipToParty | null>(null);

  const [type, setType] = useState<ShipToPartyType>("STORE");
  const [code, setCode] = useState("");
  const [name, setName] = useState("");
  const [legalEntityRef, setLegalEntityRef] = useState("");
  const [address, setAddress] = useState("");

  const list = useShipToParties({ type: typeFilter || undefined });
  const invalidate = () => void qc.invalidateQueries({ queryKey: ["ship-to-parties"] });

  const save = useMutation({
    mutationFn: () => {
      const payload = {
        type,
        code: code.trim(),
        name: name.trim(),
        legalEntityRef: legalEntityRef.trim() || null,
        address: address.trim() || null,
      };
      return editing ? shippingApi.updateParty(editing.id, payload) : shippingApi.createParty(payload);
    },
    onSuccess: () => {
      setDialogOpen(false);
      setEditing(null);
      setError(null);
      invalidate();
    },
    onError: (e) => setError(errMsg(e)),
  });

  const toggleActive = useMutation({
    mutationFn: ({ id, active }: { id: string; active: boolean }) => shippingApi.setPartyActive(id, active),
    onSuccess: () => { setError(null); invalidate(); },
    onError: (e) => setError(errMsg(e)),
  });

  const openCreate = () => {
    setEditing(null);
    setType("STORE");
    setCode("");
    setName("");
    setLegalEntityRef("");
    setAddress("");
    setDialogOpen(true);
  };

  const openEdit = (p: ShipToParty) => {
    setEditing(p);
    setType(p.type);
    setCode(p.code);
    setName(p.name);
    setLegalEntityRef(p.legalEntityRef ?? "");
    setAddress(p.address ?? "");
    setDialogOpen(true);
  };

  return (
    <Box>
      <Stack direction="row" sx={{ alignItems: "center", justifyContent: "space-between", mb: 2 }}>
        <Typography variant="h5">Ship-To Parties</Typography>
        {canManage && <Button variant="contained" onClick={openCreate}>New ship-to party</Button>}
      </Stack>

      {error && <Alert severity="error" sx={{ mb: 2 }}>{error}</Alert>}

      <Stack direction="row" spacing={2} sx={{ mb: 2 }}>
        <TextField select size="small" label="Type" value={typeFilter}
          onChange={(e) => setTypeFilter(e.target.value as ShipToPartyType | "")} sx={{ minWidth: 180 }}>
          <MenuItem value="">All types</MenuItem>
          {PARTY_TYPES.map((t) => <MenuItem key={t} value={t}>{t}</MenuItem>)}
        </TextField>
      </Stack>

      <TableContainer component={Paper}>
        <Table size="small">
          <TableHead>
            <TableRow>
              <TableCell>Code</TableCell>
              <TableCell>Name</TableCell>
              <TableCell>Type</TableCell>
              <TableCell>Legal entity ref</TableCell>
              <TableCell>Address</TableCell>
              <TableCell>Status</TableCell>
              <TableCell align="right">Actions</TableCell>
            </TableRow>
          </TableHead>
          <TableBody>
            {(list.data ?? []).map((p) => (
              <TableRow key={p.id}>
                <TableCell>{p.code}</TableCell>
                <TableCell>{p.name}</TableCell>
                <TableCell>{p.type}</TableCell>
                <TableCell>{p.legalEntityRef ?? "External (none)"}</TableCell>
                <TableCell>{p.address ?? "–"}</TableCell>
                <TableCell>
                  <Chip size="small" label={p.active ? "Active" : "Inactive"} color={p.active ? "success" : "default"} />
                </TableCell>
                <TableCell align="right">
                  {canManage && (
                    <Stack direction="row" spacing={1} sx={{ justifyContent: "flex-end" }}>
                      <Button size="small" onClick={() => openEdit(p)}>Edit</Button>
                      <Button size="small" onClick={() => toggleActive.mutate({ id: p.id, active: !p.active })}>
                        {p.active ? "Deactivate" : "Activate"}
                      </Button>
                    </Stack>
                  )}
                </TableCell>
              </TableRow>
            ))}
            {list.data?.length === 0 && (
              <TableRow><TableCell colSpan={7}>No ship-to parties registered.</TableCell></TableRow>
            )}
          </TableBody>
        </Table>
      </TableContainer>

      <Dialog open={dialogOpen} onClose={() => setDialogOpen(false)} fullWidth maxWidth="xs">
        <DialogTitle>{editing ? `Edit ${editing.code}` : "New ship-to party"}</DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ mt: 1 }}>
            <TextField select label="Type" value={type} onChange={(e) => setType(e.target.value as ShipToPartyType)}>
              {PARTY_TYPES.map((t) => <MenuItem key={t} value={t}>{t}</MenuItem>)}
            </TextField>
            <TextField label="Code" value={code} onChange={(e) => setCode(e.target.value)} />
            <TextField label="Name" value={name} onChange={(e) => setName(e.target.value)} />
            <TextField label="Legal entity ref (for internal / intercompany transfer)" value={legalEntityRef}
              onChange={(e) => setLegalEntityRef(e.target.value)} />
            <TextField label="Address" value={address} onChange={(e) => setAddress(e.target.value)} />
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setDialogOpen(false)}>Cancel</Button>
          <Button variant="contained" disabled={!code.trim() || !name.trim() || save.isPending} onClick={() => save.mutate()}>
            {editing ? "Save" : "Create"}
          </Button>
        </DialogActions>
      </Dialog>
    </Box>
  );
}
