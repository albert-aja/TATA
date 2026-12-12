import { useRef, useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { Alert, Button, Dialog, DialogActions, DialogContent, DialogTitle, IconButton, MenuItem, Stack, TextField } from "@mui/material";
import DeleteOutline from "@mui/icons-material/DeleteOutlined";
import { inventoryApi } from "../inventory/api";
import { orgApi } from "../org/api";
import { useExecute } from "./hooks";
import type { ExecKind, ExecLineInput, Genealogy, WorkOrder } from "./types";

type Mode = "issues" | "returns" | "consumptions" | "scraps";

const message = (e: unknown) => (e as { response?: { data?: { message?: string } } } | null)?.response?.data?.message ?? "The request failed";
const TITLES: Record<Mode, string> = { issues: "Issue material", returns: "Return material", consumptions: "Record consumption", scraps: "Record scrap" };
const SUBMIT: Record<Mode, string> = { issues: "Issue", returns: "Return", consumptions: "Record consumption", scraps: "Record scrap" };
const num = (n: number) => Number(n).toLocaleString("en-US", { maximumFractionDigits: 4 });

interface Draft { lineNo: string; qty: string; source: string; reason: string }
const emptyDraft = (): Draft => ({ lineNo: "", qty: "", source: "", reason: "" });

interface Props { open: boolean; onClose: () => void; mode: Mode; workOrder: WorkOrder; genealogy: Genealogy | undefined }

/** Issue / return / consume / scrap. The Idempotency-Key lives as long as the dialog (reset after a success), so a retry never posts twice. */
export default function ExecutionDialog({ open, onClose, mode, workOrder, genealogy }: Props) {
  const exec = useExecute(workOrder.id);
  const key = useRef<string>(crypto.randomUUID());
  const warehouses = useQuery({ queryKey: ["factory-warehouses", workOrder.factoryId], queryFn: () => orgApi.warehousesOfFactory(workOrder.factoryId) });
  const [warehouseId, setWarehouseId] = useState(workOrder.outputWarehouseId ?? "");
  const [lines, setLines] = useState<Draft[]>([emptyDraft()]);
  const [error, setError] = useState<string | null>(null);
  const [invalid, setInvalid] = useState(false);
  const needsWarehouse = mode === "issues" || mode === "returns";

  const stock = useQuery({ queryKey: ["stock", "wo-issue", warehouseId], queryFn: () => inventoryApi.stock({ warehouseId, inventoryClass: "RAW" }), enabled: mode === "issues" && warehouseId !== "" });
  const bins = useQuery({ queryKey: ["bins", warehouseId], queryFn: () => orgApi.bins(warehouseId), enabled: mode === "returns" && warehouseId !== "" });

  const req = (lineNo: string) => workOrder.requirements.find((r) => String(r.lineNo) === lineNo);
  const wipLots = (lineNo: string) => {
    const r = req(lineNo);
    return (genealogy?.inputs ?? [])
      .filter((i) => r && i.componentItemId === r.componentItemId)
      .map((i) => ({ ...i, wip: i.issuedQty - i.returnedQty - i.consumedQty - i.scrappedQty }))
      .filter((i) => i.wip > 0);
  };
  const setLine = (i: number, patch: Partial<Draft>) => setLines((ls) => ls.map((l, j) => (j === i ? { ...l, ...patch } : l)));
  const problem = (l: Draft) => !req(l.lineNo) || !(Number(l.qty) > 0) || (mode === "scraps" && !l.reason.trim());
  const valid = lines.length > 0 && lines.every((l) => !problem(l)) && (!needsWarehouse || warehouseId !== "");

  const toInput = (l: Draft): ExecLineInput => {
    const base: ExecLineInput = { lineNo: Number(l.lineNo), qty: Number(l.qty) };
    if (mode === "issues" && l.source) {
      const row = (stock.data ?? []).find((s) => `${s.binId ?? ""}|${s.lotId ?? ""}|${s.itemId}` === l.source);
      if (row?.binId) base.binId = row.binId;
      if (row?.lotId) base.lotId = row.lotId;
    } else if (mode === "returns" && l.source) {
      const [bin, lot] = l.source.split("|");
      if (bin) base.binId = bin;
      if (lot) base.lotId = lot;
    } else if ((mode === "consumptions" || mode === "scraps") && l.source) {
      base.lotId = l.source;
    }
    if (mode === "scraps") base.reasonCode = l.reason.trim();
    return base;
  };

  const submit = async () => {
    setError(null);
    if (!valid) {
      setInvalid(true);
      return;
    }
    const kind: ExecKind = mode;
    const body = needsWarehouse ? { warehouseId, lines: lines.map(toInput) } : { lines: lines.map(toInput) };
    try {
      await exec.mutateAsync({ kind, key: key.current, body });
      key.current = crypto.randomUUID();
      onClose();
    } catch (e) {
      setError(message(e));
    }
  };

  return (
    <Dialog open={open} onClose={onClose} fullWidth maxWidth="md">
      <DialogTitle>{TITLES[mode]}</DialogTitle>
      <DialogContent>
        <Stack spacing={2} sx={{ mt: 1 }}>
          {needsWarehouse && (
            <TextField select label="Warehouse" value={warehouseId} onChange={(e) => setWarehouseId(e.target.value)} error={invalid && !warehouseId}
              helperText={invalid && !warehouseId ? "Choose a warehouse" : undefined}>
              {(warehouses.data ?? []).map((w) => <MenuItem key={w.id} value={w.id}>{w.code} – {w.name}</MenuItem>)}
            </TextField>
          )}
          {lines.map((l, i) => {
            const r = req(l.lineNo);
            const lots = mode === "issues" ? [] : wipLots(l.lineNo);
            const sources = mode === "issues" ? (stock.data ?? []).filter((s) => r && s.itemId === r.componentItemId && s.qtyOnHand > 0) : [];
            return (
              <Stack key={i} direction={{ xs: "column", md: "row" }} spacing={1} sx={{ alignItems: "flex-start" }}>
                <TextField select size="small" label="Component" value={l.lineNo} sx={{ minWidth: 240 }} onChange={(e) => setLine(i, { lineNo: e.target.value, source: "" })}
                  error={invalid && !r} helperText={invalid && !r ? "Choose a component" : undefined}>
                  {workOrder.requirements.map((q) => (
                    <MenuItem key={q.lineNo} value={String(q.lineNo)}>{q.lineNo} – {q.componentCode} (required {num(q.requiredQty)} {q.uom})</MenuItem>
                  ))}
                </TextField>
                {mode === "issues" && (
                  <TextField select size="small" label="Source stock" value={l.source} sx={{ minWidth: 240 }} onChange={(e) => setLine(i, { source: e.target.value })}>
                    <MenuItem value="">Any (no bin / lot)</MenuItem>
                    {sources.map((s) => {
                      const k = `${s.binId ?? ""}|${s.lotId ?? ""}|${s.itemId}`;
                      const avail = s.qtyAvailable ?? (s.qtyOnHand - (s.qtyReserved ?? 0));
                      return <MenuItem key={k} value={k}>{s.lotNo ? `Lot ${s.lotNo}` : "No lot"} – {num(avail)} available ({num(s.qtyOnHand)} on hand)</MenuItem>;
                    })}
                  </TextField>
                )}
                {mode === "returns" && (
                  <>
                    <TextField select size="small" label="Bin" value={l.source.split("|")[0] ?? ""} sx={{ minWidth: 140 }}
                      onChange={(e) => setLine(i, { source: `${e.target.value}|${l.source.split("|")[1] ?? ""}` })}>
                      <MenuItem value="">No bin</MenuItem>
                      {(bins.data ?? []).map((b) => <MenuItem key={b.id} value={b.id}>{b.code}</MenuItem>)}
                    </TextField>
                    <TextField select size="small" label="Lot" value={l.source.split("|")[1] ?? ""} sx={{ minWidth: 160 }}
                      onChange={(e) => setLine(i, { source: `${l.source.split("|")[0] ?? ""}|${e.target.value}` })}>
                      <MenuItem value="">No lot</MenuItem>
                      {lots.filter((x) => x.lotId).map((x) => <MenuItem key={x.lotId} value={x.lotId!}>{x.lotNo} – {num(x.wip)} with order</MenuItem>)}
                    </TextField>
                  </>
                )}
                {(mode === "consumptions" || mode === "scraps") && (
                  <TextField select size="small" label="Lot" value={l.source} sx={{ minWidth: 200 }} onChange={(e) => setLine(i, { source: e.target.value })}>
                    <MenuItem value="">No lot</MenuItem>
                    {lots.filter((x) => x.lotId).map((x) => <MenuItem key={x.lotId} value={x.lotId!}>{x.lotNo} – {num(x.wip)} with order</MenuItem>)}
                  </TextField>
                )}
                <TextField size="small" label="Qty" type="number" value={l.qty} sx={{ width: 110 }} onChange={(e) => setLine(i, { qty: e.target.value })}
                  error={invalid && !(Number(l.qty) > 0)} slotProps={{ htmlInput: { "aria-label": `Qty line ${i + 1}` } }} />
                {mode === "scraps" && (
                  <TextField size="small" label="Reason" value={l.reason} sx={{ minWidth: 160 }} onChange={(e) => setLine(i, { reason: e.target.value })}
                    error={invalid && !l.reason.trim()} helperText={invalid && !l.reason.trim() ? "Required" : undefined} />
                )}
                <IconButton aria-label={`Remove line ${i + 1}`} disabled={lines.length === 1} onClick={() => setLines((ls) => ls.filter((_, j) => j !== i))}><DeleteOutline /></IconButton>
              </Stack>
            );
          })}
          <div><Button onClick={() => setLines((ls) => [...ls, emptyDraft()])}>Add line</Button></div>
          {error && <Alert severity="error">{error}</Alert>}
        </Stack>
      </DialogContent>
      <DialogActions>
        <Button onClick={onClose}>Cancel</Button>
        <Button variant="contained" onClick={() => void submit()}>{SUBMIT[mode]}</Button>
      </DialogActions>
    </Dialog>
  );
}
