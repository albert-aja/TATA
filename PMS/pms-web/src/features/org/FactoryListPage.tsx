import { useState } from "react";
import { Link as RouterLink } from "react-router-dom";
import { Box, Button, Link, Paper, Stack, Table, TableBody, TableCell, TableContainer, TableHead, TableRow, Typography } from "@mui/material";
import { useAuthStore } from "../../store/authStore";
import FactoryFormDialog from "./FactoryFormDialog";
import { useFactories, useLegalEntities } from "./hooks";
import LegalEntityFormDialog from "./LegalEntityFormDialog";

export default function FactoryListPage() {
  const factories = useFactories();
  const entities = useLegalEntities();
  const canManage = useAuthStore((s) => s.hasPermission("ORG_MANAGE"));
  const [factoryOpen, setFactoryOpen] = useState(false);
  const [entityOpen, setEntityOpen] = useState(false);
  const entityName = (id: string) => entities.data?.find((e) => e.id === id)?.code ?? "";

  return (
    <Box>
      <Stack direction="row" sx={{ alignItems: "center", justifyContent: "space-between", mb: 2 }}>
        <Typography variant="h5">Factories</Typography>
        {canManage && (
          <Stack direction="row" spacing={1}>
            <Button variant="outlined" onClick={() => setEntityOpen(true)}>New legal entity</Button>
            <Button variant="contained" onClick={() => setFactoryOpen(true)}>New factory</Button>
          </Stack>
        )}
      </Stack>
      <TableContainer component={Paper}>
        <Table size="small">
          <TableHead><TableRow><TableCell>Code</TableCell><TableCell>Name</TableCell><TableCell>Legal entity</TableCell><TableCell>Status</TableCell></TableRow></TableHead>
          <TableBody>
            {(factories.data ?? []).map((f) => (
              <TableRow key={f.id} hover>
                <TableCell>{f.code}</TableCell>
                <TableCell><Link component={RouterLink} to={`/admin/factories/${f.id}`}>{f.name}</Link></TableCell>
                <TableCell>{entityName(f.legalEntityId)}</TableCell>
                <TableCell>{f.active ? "Active" : "Inactive"}</TableCell>
              </TableRow>
            ))}
            {factories.data?.length === 0 && (
              <TableRow><TableCell colSpan={4}>No factories to show.</TableCell></TableRow>
            )}
          </TableBody>
        </Table>
      </TableContainer>
      {canManage && <FactoryFormDialog open={factoryOpen} onClose={() => setFactoryOpen(false)} />}
      {canManage && <LegalEntityFormDialog open={entityOpen} onClose={() => setEntityOpen(false)} />}
    </Box>
  );
}
