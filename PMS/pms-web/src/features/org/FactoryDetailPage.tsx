import { useState } from "react";
import { Link as RouterLink, useParams } from "react-router-dom";
import { Alert, Box, Button, Link, Paper, Stack, Table, TableBody, TableCell, TableContainer, TableHead, TableRow, Typography } from "@mui/material";
import PageSkeleton from "../../components/PageSkeleton";
import { useAuthStore } from "../../store/authStore";
import { useFactory, useWarehouses } from "./hooks";
import WarehouseFormDialog from "./WarehouseFormDialog";

function statusOf(error: unknown): number | undefined {
  return (error as { response?: { status?: number } } | null)?.response?.status;
}

export default function FactoryDetailPage() {
  const { id = "" } = useParams();
  const factory = useFactory(id);
  const warehouses = useWarehouses(id);
  const canManage = useAuthStore((s) => s.hasPermission("ORG_MANAGE"));
  const [open, setOpen] = useState(false);

  if (factory.isLoading) return <PageSkeleton />;
  if (factory.isError) {
    return (
      <Box>
        <Alert severity="warning">{statusOf(factory.error) === 404 ? "Factory not found or you have no access to it." : "Could not load the factory."}</Alert>
        <Link component={RouterLink} to="/admin/factories">Back to factories</Link>
      </Box>
    );
  }
  const f = factory.data!;

  return (
    <Box>
      <Link component={RouterLink} to="/admin/factories">← Factories</Link>
      <Typography variant="h5" sx={{ mt: 1 }}>{f.name}</Typography>
      <Typography color="text.secondary" gutterBottom>{f.code} · {f.timezone}{f.address ? ` · ${f.address}` : ""}</Typography>
      <Stack direction="row" sx={{ alignItems: "center", justifyContent: "space-between", my: 2 }}>
        <Typography variant="h6">Warehouses</Typography>
        {canManage && <Button variant="contained" onClick={() => setOpen(true)}>New warehouse</Button>}
      </Stack>
      <TableContainer component={Paper}>
        <Table size="small">
          <TableHead><TableRow><TableCell>Code</TableCell><TableCell>Name</TableCell><TableCell>Type</TableCell><TableCell>Status</TableCell></TableRow></TableHead>
          <TableBody>
            {(warehouses.data ?? []).map((w) => (
              <TableRow key={w.id}><TableCell>{w.code}</TableCell><TableCell>{w.name}</TableCell><TableCell>{w.type}</TableCell><TableCell>{w.active ? "Active" : "Inactive"}</TableCell></TableRow>
            ))}
            {warehouses.data?.length === 0 && <TableRow><TableCell colSpan={4}>No warehouses you can see.</TableCell></TableRow>}
          </TableBody>
        </Table>
      </TableContainer>
      {canManage && <WarehouseFormDialog factoryId={id} open={open} onClose={() => setOpen(false)} />}
    </Box>
  );
}
