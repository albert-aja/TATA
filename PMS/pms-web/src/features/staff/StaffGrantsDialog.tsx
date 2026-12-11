import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { Box, Button, Chip, Dialog, DialogActions, DialogContent, DialogTitle, MenuItem, Stack, Table, TableBody, TableCell, TableHead, TableRow, TextField, Typography } from "@mui/material";
import { useAuthStore, type ScopeType } from "../../store/authStore";
import { orgApi } from "../org/api";
import { rolesApi } from "../roles/api";
import { useCreateGrant, useGrants, useRevokeGrant } from "./hooks";
import { grantState, type StaffMember } from "./types";

const SCOPE_TYPES: ScopeType[] = ["ORG", "LEGAL_ENTITY", "FACTORY", "WAREHOUSE"];

function describeScope(g: { scopeType: ScopeType; scopeName: string | null; scopeId: string | null }) {
  return g.scopeType === "ORG" ? "Whole organization" : g.scopeName ?? g.scopeId ?? "";
}

export default function StaffGrantsDialog({ staff, open, onClose }: { staff: StaffMember; open: boolean; onClose: () => void }) {
  const canGrant = useAuthStore((s) => s.hasPermission("SCOPE_GRANT"));
  const grants = useGrants(staff.id, open);
  const roles = useQuery({ queryKey: ["roles"], queryFn: rolesApi.list, enabled: open && canGrant });
  const entities = useQuery({ queryKey: ["legal-entities"], queryFn: orgApi.legalEntities, enabled: open && canGrant });
  const factories = useQuery({ queryKey: ["factories"], queryFn: orgApi.factories, enabled: open && canGrant });
  const warehouses = useQuery({ queryKey: ["all-warehouses"], queryFn: orgApi.warehouses, enabled: open && canGrant });
  const create = useCreateGrant(staff.id);
  const revoke = useRevokeGrant(staff.id);

  const [roleCode, setRoleCode] = useState("");
  const [scopeType, setScopeType] = useState<ScopeType | "">("");
  const [scopeId, setScopeId] = useState("");
  const [validFrom, setValidFrom] = useState("");
  const [validTo, setValidTo] = useState("");
  const [error, setError] = useState<string | null>(null);

  const targets: { id: string; label: string }[] =
    scopeType === "LEGAL_ENTITY" ? (entities.data ?? []).map((e) => ({ id: e.id, label: `${e.code} – ${e.name}` }))
    : scopeType === "FACTORY" ? (factories.data ?? []).map((f) => ({ id: f.id, label: `${f.code} – ${f.name}` }))
    : scopeType === "WAREHOUSE" ? (warehouses.data ?? []).map((w) => ({ id: w.id, label: `${w.code} – ${w.name}` }))
    : [];

  const add = async () => {
    if (!roleCode) return setError("Select a role");
    if (!scopeType) return setError("Select a scope type");
    if (scopeType !== "ORG" && !scopeId) return setError("Select a scope target");
    setError(null);
    await create.mutateAsync({
      roleCode, scopeType, scopeId: scopeType === "ORG" ? null : scopeId,
      validFrom: validFrom ? new Date(validFrom).toISOString() : undefined,
      validTo: validTo ? new Date(validTo).toISOString() : undefined,
    });
    setRoleCode(""); setScopeType(""); setScopeId(""); setValidFrom(""); setValidTo("");
  };

  return (
    <Dialog open={open} onClose={onClose} fullWidth maxWidth="md">
      <DialogTitle>Access of {staff.fullName}</DialogTitle>
      <DialogContent>
        <Table size="small" sx={{ mb: 3 }}>
          <TableHead><TableRow><TableCell>Role</TableCell><TableCell>Scope</TableCell><TableCell>Valid</TableCell><TableCell>Status</TableCell><TableCell /></TableRow></TableHead>
          <TableBody>
            {(grants.data ?? []).map((g) => {
              const state = grantState(g);
              return (
                <TableRow key={g.id}>
                  <TableCell>{g.roleCode}</TableCell>
                  <TableCell>{describeScope(g)}</TableCell>
                  <TableCell>{g.validFrom ? new Date(g.validFrom).toLocaleDateString() : "–"} → {g.validTo ? new Date(g.validTo).toLocaleDateString() : "–"}</TableCell>
                  <TableCell><Chip size="small" label={state} color={state === "Active" ? "success" : "default"} /></TableCell>
                  <TableCell>
                    {canGrant && state !== "Revoked" && state !== "Expired" && (
                      <Button size="small" color="error" onClick={() => revoke.mutate(g.id)}>Revoke</Button>
                    )}
                  </TableCell>
                </TableRow>
              );
            })}
            {grants.data?.length === 0 && <TableRow><TableCell colSpan={5}>No grants yet.</TableCell></TableRow>}
          </TableBody>
        </Table>

        {canGrant && (
          <Box>
            <Typography variant="subtitle1" gutterBottom>Add grant</Typography>
            <Stack direction={{ xs: "column", md: "row" }} spacing={2} sx={{ alignItems: "flex-start" }}>
              <TextField select label="Role" value={roleCode} onChange={(e) => setRoleCode(e.target.value)} sx={{ minWidth: 200 }}>
                {(roles.data ?? []).map((r) => <MenuItem key={r.id} value={r.code}>{r.code}</MenuItem>)}
              </TextField>
              <TextField select label="Scope type" value={scopeType} onChange={(e) => { setScopeType(e.target.value as ScopeType); setScopeId(""); }} sx={{ minWidth: 180 }}>
                {SCOPE_TYPES.map((t) => <MenuItem key={t} value={t}>{t}</MenuItem>)}
              </TextField>
              {scopeType && scopeType !== "ORG" && (
                <TextField select label="Scope target" value={scopeId} onChange={(e) => setScopeId(e.target.value)} sx={{ minWidth: 220 }}>
                  {targets.map((t) => <MenuItem key={t.id} value={t.id}>{t.label}</MenuItem>)}
                </TextField>
              )}
              <TextField label="Valid from" type="datetime-local" value={validFrom} onChange={(e) => setValidFrom(e.target.value)} slotProps={{ inputLabel: { shrink: true } }} />
              <TextField label="Valid to" type="datetime-local" value={validTo} onChange={(e) => setValidTo(e.target.value)} slotProps={{ inputLabel: { shrink: true } }} />
            </Stack>
            {error && <Typography color="error" sx={{ mt: 1 }}>{error}</Typography>}
            <Button variant="contained" sx={{ mt: 2 }} onClick={add} disabled={create.isPending}>Add grant</Button>
          </Box>
        )}
      </DialogContent>
      <DialogActions><Button onClick={onClose}>Close</Button></DialogActions>
    </Dialog>
  );
}
