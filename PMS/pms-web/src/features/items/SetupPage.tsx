import { useState } from "react";
import {
  Box, Button, Paper, Stack, Switch, Tab, Table, TableBody, TableCell, TableContainer, TableHead, TableRow, Tabs, Typography,
} from "@mui/material";
import { useAuthStore } from "../../store/authStore";
import CategoryFormDialog from "./CategoryFormDialog";
import ConversionFormDialog from "./ConversionFormDialog";
import { useCategories, useConversions, useUoms, useUpdateCategory } from "./hooks";
import UomFormDialog from "./UomFormDialog";
import type { Category } from "./types";

/** Flattens the category list into depth-first rows with their depth, children sorted by code. */
function tree(categories: Category[]): { category: Category; depth: number }[] {
  const byParent = new Map<string | null, Category[]>();
  categories.forEach((c) => byParent.set(c.parentId, [...(byParent.get(c.parentId) ?? []), c]));
  const out: { category: Category; depth: number }[] = [];
  const visit = (parent: string | null, depth: number, seen: Set<string>) => {
    [...(byParent.get(parent) ?? [])].sort((a, b) => a.code.localeCompare(b.code)).forEach((c) => {
      if (seen.has(c.id)) return;
      out.push({ category: c, depth });
      visit(c.id, depth + 1, new Set(seen).add(c.id));
    });
  };
  visit(null, 0, new Set());
  return out;
}

export default function SetupPage() {
  const canManage = useAuthStore((s) => s.hasOrgWide("ITEM_MANAGE"));
  const [tab, setTab] = useState(0);
  const [uomOpen, setUomOpen] = useState(false);
  const [convOpen, setConvOpen] = useState(false);
  const [catOpen, setCatOpen] = useState(false);
  const uoms = useUoms();
  const conversions = useConversions();
  const categories = useCategories();
  const updateCategory = useUpdateCategory();

  const header = (title: string, label: string, onClick: () => void) => (
    <Stack direction="row" sx={{ alignItems: "center", justifyContent: "space-between", mb: 2 }}>
      <Typography variant="h6">{title}</Typography>
      {canManage && <Button variant="contained" onClick={onClick}>{label}</Button>}
    </Stack>
  );

  return (
    <Box>
      <Typography variant="h5" gutterBottom>Units &amp; categories</Typography>
      <Tabs value={tab} onChange={(_e, v: number) => setTab(v)} sx={{ mb: 2 }}>
        <Tab label="Units" /><Tab label="Conversions" /><Tab label="Categories" />
      </Tabs>

      {tab === 0 && (
        <Box>
          {header("Units of measure", "New unit", () => setUomOpen(true))}
          <TableContainer component={Paper}><Table size="small">
            <TableHead><TableRow><TableCell>Code</TableCell><TableCell>Name</TableCell><TableCell>Dimension</TableCell></TableRow></TableHead>
            <TableBody>{(uoms.data ?? []).map((u) => <TableRow key={u.code}><TableCell>{u.code}</TableCell><TableCell>{u.name}</TableCell><TableCell>{u.dimension}</TableCell></TableRow>)}</TableBody>
          </Table></TableContainer>
        </Box>
      )}

      {tab === 1 && (
        <Box>
          {header("Global conversions", "New conversion", () => setConvOpen(true))}
          <TableContainer component={Paper}><Table size="small">
            <TableHead><TableRow><TableCell>From</TableCell><TableCell>To</TableCell><TableCell>Factor</TableCell></TableRow></TableHead>
            <TableBody>{(conversions.data ?? []).map((c) => <TableRow key={c.id}><TableCell>{c.fromUom}</TableCell><TableCell>{c.toUom}</TableCell><TableCell>{c.factor}</TableCell></TableRow>)}</TableBody>
          </Table></TableContainer>
        </Box>
      )}

      {tab === 2 && (
        <Box>
          {header("Item categories", "New category", () => setCatOpen(true))}
          <TableContainer component={Paper}><Table size="small">
            <TableHead><TableRow><TableCell>Category</TableCell><TableCell>Code</TableCell><TableCell>Active</TableCell></TableRow></TableHead>
            <TableBody>
              {tree(categories.data ?? []).map(({ category: c, depth }) => (
                <TableRow key={c.id} data-depth={depth}>
                  <TableCell sx={{ pl: 2 + depth * 3 }}>{c.name}</TableCell>
                  <TableCell>{c.code}</TableCell>
                  <TableCell>
                    {canManage ? (
                      <Switch size="small" checked={c.active} slotProps={{ input: { "aria-label": `Active ${c.name}` } }}
                        onChange={(e) => updateCategory.mutate({ id: c.id, name: c.name, parentId: c.parentId, active: e.target.checked, version: c.version })} />
                    ) : (c.active ? "Yes" : "No")}
                  </TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table></TableContainer>
        </Box>
      )}

      {canManage && <UomFormDialog open={uomOpen} onClose={() => setUomOpen(false)} />}
      {canManage && <ConversionFormDialog open={convOpen} onClose={() => setConvOpen(false)} />}
      {canManage && <CategoryFormDialog open={catOpen} onClose={() => setCatOpen(false)} />}
    </Box>
  );
}
