import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { Link as RouterLink, useParams } from "react-router-dom";
import {
  Alert, Box, Button, Chip, Link, Paper, Stack, Table, TableBody, TableCell, TableContainer, TableHead, TableRow, Typography,
} from "@mui/material";
import PageSkeleton from "../../components/PageSkeleton";
import { useAuthStore } from "../../store/authStore";
import { orgApi } from "../org/api";
import { itemsApi } from "./api";
import { useItem, useItemFactories, useSetItemActive } from "./hooks";
import ItemFactoryDialog from "./ItemFactoryDialog";
import ItemFormDialog from "./ItemFormDialog";
import { KIND_LABELS } from "./types";

const statusOf = (e: unknown) => (e as { response?: { status?: number } } | null)?.response?.status;

export default function ItemDetailPage() {
  const { id = "" } = useParams();
  const item = useItem(id);
  const rows = useItemFactories(id);
  const factories = useQuery({ queryKey: ["factories"], queryFn: orgApi.factories });
  const warehouses = useQuery({ queryKey: ["all-warehouses"], queryFn: orgApi.warehouses });
  const conversions = useQuery({ queryKey: ["item-conversions", id], queryFn: () => itemsApi.conversions(id) });
  const setActive = useSetItemActive(id);
  const canManageMaster = useAuthStore((s) => s.hasOrgWide("ITEM_MANAGE"));
  const canManageSomewhere = useAuthStore((s) => s.hasPermission("ITEM_MANAGE"));
  const [editOpen, setEditOpen] = useState(false);
  const [factoryOpen, setFactoryOpen] = useState(false);

  if (item.isLoading) return <PageSkeleton />;
  if (item.isError) {
    return (
      <Box>
        <Alert severity="warning">{statusOf(item.error) === 404 ? "Item not found." : "Could not load the item."}</Alert>
        <Link component={RouterLink} to="/items">Back to items</Link>
      </Box>
    );
  }
  const i = item.data!;
  const factoryName = (fid: string) => factories.data?.find((f) => f.id === fid)?.name ?? fid;
  const warehouseName = (wid: string | null) => (wid ? warehouses.data?.find((w) => w.id === wid)?.name ?? wid : "–");

  return (
    <Box>
      <Link component={RouterLink} to="/items">← Items</Link>
      <Stack direction="row" sx={{ alignItems: "center", justifyContent: "space-between", mt: 1, mb: 1 }}>
        <Typography variant="h5">{i.name}</Typography>
        {canManageMaster && (
          <Stack direction="row" spacing={1}>
            <Button variant="outlined" onClick={() => setEditOpen(true)}>Edit</Button>
            <Button color={i.status === "ACTIVE" ? "error" : "primary"} onClick={() => setActive.mutate(i.status !== "ACTIVE")}>
              {i.status === "ACTIVE" ? "Deactivate" : "Activate"}
            </Button>
          </Stack>
        )}
      </Stack>
      <Typography color="text.secondary" gutterBottom>
        {i.code} · {KIND_LABELS[i.kind]} · base unit {i.baseUom} · {i.status === "ACTIVE" ? "Active" : "Inactive"}
      </Typography>
      <Stack direction="row" sx={{ gap: 1, flexWrap: "wrap", mb: 2 }}>
        {i.isLotTracked && <Chip size="small" label="Lot tracked" />}
        {i.isSerialTracked && <Chip size="small" label="Serial tracked" />}
        {i.shelfLifeDays ? <Chip size="small" label={`Shelf life ${i.shelfLifeDays} days`} /> : null}
        {i.gtin ? <Chip size="small" label={`GTIN ${i.gtin}`} /> : null}
        {i.isPurchased && <Chip size="small" label="Purchased" />}
        {i.isManufactured && <Chip size="small" label="Manufactured" />}
        {i.isSoldExternally && <Chip size="small" label="Sold externally" />}
        {i.costGranularity === "UNIT" && <Chip size="small" color="info" label="Unit costing" />}
      </Stack>

      <Stack direction="row" sx={{ alignItems: "center", justifyContent: "space-between", my: 2 }}>
        <Typography variant="h6">Active in factories</Typography>
        {canManageSomewhere && <Button variant="contained" onClick={() => setFactoryOpen(true)}>Set in factory</Button>}
      </Stack>
      <TableContainer component={Paper}>
        <Table size="small">
          <TableHead><TableRow><TableCell>Factory</TableCell><TableCell>Active</TableCell><TableCell>Default warehouse</TableCell><TableCell>Reorder point</TableCell><TableCell>Safety stock</TableCell></TableRow></TableHead>
          <TableBody>
            {(rows.data ?? []).map((r) => (
              <TableRow key={r.factoryId}>
                <TableCell>{factoryName(r.factoryId)}</TableCell>
                <TableCell>{r.active ? "Yes" : "No"}</TableCell>
                <TableCell>{warehouseName(r.defaultWarehouseId)}</TableCell>
                <TableCell>{r.reorderPoint ?? "–"}</TableCell>
                <TableCell>{r.safetyStock ?? "–"}</TableCell>
              </TableRow>
            ))}
            {rows.data?.length === 0 && <TableRow><TableCell colSpan={5}>Not set in any factory you can see.</TableCell></TableRow>}
          </TableBody>
        </Table>
      </TableContainer>
      <Typography variant="h6" sx={{ mt: 3, mb: 1 }}>Conversions for this item</Typography>
      <TableContainer component={Paper}>
        <Table size="small">
          <TableHead><TableRow><TableCell>From</TableCell><TableCell>To</TableCell><TableCell>Factor</TableCell></TableRow></TableHead>
          <TableBody>
            {(conversions.data ?? []).map((c) => (
              <TableRow key={c.id}><TableCell>{c.fromUom}</TableCell><TableCell>{c.toUom}</TableCell><TableCell>{c.factor}</TableCell></TableRow>
            ))}
            {conversions.data?.length === 0 && <TableRow><TableCell colSpan={3}>No item-specific conversions (global conversions apply).</TableCell></TableRow>}
          </TableBody>
        </Table>
      </TableContainer>
      {canManageMaster && editOpen && <ItemFormDialog open onClose={() => setEditOpen(false)} item={i} />}
      {canManageSomewhere && <ItemFactoryDialog itemId={id} open={factoryOpen} onClose={() => setFactoryOpen(false)} existing={rows.data ?? []} />}
    </Box>
  );
}
