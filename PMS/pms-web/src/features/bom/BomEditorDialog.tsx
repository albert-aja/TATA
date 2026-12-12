import { useState } from "react";
import {
  Alert, Button, Checkbox, Dialog, DialogActions, DialogContent, DialogTitle, FormControlLabel, IconButton, MenuItem, Stack, TextField, Typography,
} from "@mui/material";
import DeleteOutline from "@mui/icons-material/DeleteOutlined";
import { useItems, useUoms } from "../items/hooks";
import { useCreateBom, useUpdateBomVersion } from "./hooks";
import type { BomContentInput, BomVersion, IssueMethod } from "./types";

interface LineDraft { componentItemId: string; qty: string; uom: string; scrap: string; issueMethod: IssueMethod; optional: boolean }

const message = (e: unknown) => (e as { response?: { data?: { message?: string } } } | null)?.response?.data?.message ?? "Could not save the BOM";
const emptyLine = (): LineDraft => ({ componentItemId: "", qty: "", uom: "", scrap: "0", issueMethod: "MANUAL", optional: false });

interface Props {
  open: boolean;
  onClose: () => void;
  /** Present when editing a draft; absent when creating a new BOM. */
  version?: BomVersion;
  bomId?: string;
  /** Called with the BOM id after a successful create. */
  onCreated?: (bomId: string) => void;
}

export default function BomEditorDialog({ open, onClose, version, bomId, onCreated }: Props) {
  const editing = version !== undefined && bomId !== undefined;
  const items = useItems({ status: "ACTIVE" });
  const uoms = useUoms();
  const create = useCreateBom();
  const update = useUpdateBomVersion(bomId ?? "", version?.versionNo ?? 0);

  const manufactured = (items.data ?? []).filter((i) => i.kind === "FINISHED_GOOD" || i.kind === "SEMI_FINISHED");
  const [itemId, setItemId] = useState("");
  const [baseQty, setBaseQty] = useState(version ? String(version.baseQty) : "1");
  const [baseUom, setBaseUom] = useState(version?.baseUom ?? "");
  const [yieldPct, setYieldPct] = useState(version ? String(version.yieldPct) : "100");
  const [changeNote, setChangeNote] = useState(version?.changeNote ?? "");
  const [lines, setLines] = useState<LineDraft[]>(
    version ? version.lines.map((l) => ({ componentItemId: l.componentItemId, qty: String(l.qtyPerBase), uom: l.uom, scrap: String(l.scrapPct), issueMethod: l.issueMethod, optional: l.optional })) : [emptyLine()],
  );
  const [error, setError] = useState<string | null>(null);
  const [invalid, setInvalid] = useState(false);

  const itemById = (id: string) => (items.data ?? []).find((i) => i.id === id);
  const setLine = (index: number, patch: Partial<LineDraft>) => setLines((ls) => ls.map((l, i) => (i === index ? { ...l, ...patch } : l)));
  const pickHeaderItem = (id: string) => {
    setItemId(id);
    if (!baseUom) setBaseUom(itemById(id)?.baseUom ?? "");
  };
  const pickComponent = (index: number, id: string) => setLine(index, { componentItemId: id, uom: lines[index].uom || itemById(id)?.baseUom || "" });

  const lineProblem = (l: LineDraft, index: number) =>
    !l.componentItemId || !l.uom || !(Number(l.qty) > 0) || lines.findIndex((o) => o.componentItemId === l.componentItemId) !== index;
  const headerProblem = (!editing && !itemId) || !(Number(baseQty) > 0) || !baseUom || !(Number(yieldPct) > 0 && Number(yieldPct) <= 100);
  const valid = !headerProblem && lines.length > 0 && lines.every((l, i) => !lineProblem(l, i));

  const save = async () => {
    setError(null);
    if (!valid) {
      setInvalid(true);
      return;
    }
    const content: BomContentInput = {
      baseQty: Number(baseQty), baseUom, yieldPct: Number(yieldPct), changeNote: changeNote.trim() || undefined, version: version?.version,
      lines: lines.map((l) => ({ componentItemId: l.componentItemId, qtyPerBase: Number(l.qty), uom: l.uom, scrapPct: Number(l.scrap) || 0, issueMethod: l.issueMethod, optional: l.optional })),
    };
    try {
      if (editing) {
        await update.mutateAsync(content);
      } else {
        const created = await create.mutateAsync({ itemId, content });
        onCreated?.(created.bomId);
      }
      onClose();
    } catch (e) {
      setError(message(e));
    }
  };

  return (
    <Dialog open={open} onClose={onClose} fullWidth maxWidth="md">
      <DialogTitle>{editing ? `Edit draft – version ${version.versionNo}` : "New bill of material"}</DialogTitle>
      <DialogContent>
        <Stack spacing={2} sx={{ mt: 1 }}>
          {!editing && (
            <TextField select label="Product" value={itemId} onChange={(e) => pickHeaderItem(e.target.value)} error={invalid && !itemId}
              helperText={invalid && !itemId ? "Choose the finished or semi-finished item" : "Finished and semi-finished items only"}>
              {manufactured.map((i) => <MenuItem key={i.id} value={i.id}>{i.code} – {i.name}</MenuItem>)}
            </TextField>
          )}
          <Stack direction={{ xs: "column", sm: "row" }} spacing={2}>
            <TextField label="Base quantity" type="number" value={baseQty} onChange={(e) => setBaseQty(e.target.value)} error={invalid && !(Number(baseQty) > 0)} />
            <TextField select label="Base unit" value={baseUom} onChange={(e) => setBaseUom(e.target.value)} sx={{ minWidth: 120 }} error={invalid && !baseUom}>
              {(uoms.data ?? []).map((u) => <MenuItem key={u.code} value={u.code}>{u.code}</MenuItem>)}
            </TextField>
            <TextField label="Yield %" type="number" value={yieldPct} onChange={(e) => setYieldPct(e.target.value)} error={invalid && !(Number(yieldPct) > 0 && Number(yieldPct) <= 100)} />
            <TextField label="Change note" fullWidth value={changeNote} onChange={(e) => setChangeNote(e.target.value)} />
          </Stack>
          <Typography variant="subtitle2">Components (per base quantity)</Typography>
          {lines.map((l, i) => (
            <Stack key={i} direction={{ xs: "column", md: "row" }} spacing={1} sx={{ alignItems: "center" }}>
              <TextField select size="small" label="Component" value={l.componentItemId} onChange={(e) => pickComponent(i, e.target.value)} sx={{ minWidth: 240 }}
                error={invalid && lineProblem(l, i)} helperText={invalid && lineProblem(l, i) ? "Item, quantity and unit are required; no duplicates" : undefined}>
                {(items.data ?? []).filter((it) => it.kind !== "BY_PRODUCT").map((it) => <MenuItem key={it.id} value={it.id}>{it.code} – {it.name}</MenuItem>)}
              </TextField>
              <TextField size="small" label="Qty" type="number" value={l.qty} onChange={(e) => setLine(i, { qty: e.target.value })} sx={{ width: 110 }} />
              <TextField select size="small" label="Unit" value={l.uom} onChange={(e) => setLine(i, { uom: e.target.value })} sx={{ width: 100 }}>
                {(uoms.data ?? []).map((u) => <MenuItem key={u.code} value={u.code}>{u.code}</MenuItem>)}
              </TextField>
              <TextField size="small" label="Scrap %" type="number" value={l.scrap} onChange={(e) => setLine(i, { scrap: e.target.value })} sx={{ width: 100 }} />
              <TextField select size="small" label="Issue" value={l.issueMethod} onChange={(e) => setLine(i, { issueMethod: e.target.value as IssueMethod })} sx={{ width: 130 }}>
                <MenuItem value="MANUAL">Manual</MenuItem>
                <MenuItem value="BACKFLUSH">Backflush</MenuItem>
              </TextField>
              <FormControlLabel control={<Checkbox checked={l.optional} onChange={(e) => setLine(i, { optional: e.target.checked })} />} label="Optional" />
              <IconButton aria-label={`Remove line ${i + 1}`} disabled={lines.length === 1} onClick={() => setLines((ls) => ls.filter((_, j) => j !== i))}><DeleteOutline /></IconButton>
            </Stack>
          ))}
          <div><Button onClick={() => setLines((ls) => [...ls, emptyLine()])}>Add component</Button></div>
          {error && <Alert severity="error">{error}</Alert>}
        </Stack>
      </DialogContent>
      <DialogActions>
        <Button onClick={onClose}>Cancel</Button>
        <Button variant="contained" onClick={() => void save()}>{editing ? "Save draft" : "Create BOM"}</Button>
      </DialogActions>
    </Dialog>
  );
}
