import { useMemo, useState } from "react";
import { zodResolver } from "@hookform/resolvers/zod";
import { useQuery } from "@tanstack/react-query";
import { Alert, Box, Button, IconButton, Link, MenuItem, Paper, Stack, TextField, Typography } from "@mui/material";
import DeleteIcon from "@mui/icons-material/Delete";
import { Controller, useFieldArray, useForm, useWatch, type Control } from "react-hook-form";
import { Link as RouterLink, useNavigate, useParams, useSearchParams } from "react-router-dom";
import { z } from "zod";
import PageSkeleton from "../../components/PageSkeleton";
import { itemsApi } from "../items/api";
import type { Item } from "../items/types";
import { orgApi } from "../org/api";
import { procurementApi } from "./api";
import { useCreateReceipt, useSuppliers, useUpdateReceipt } from "./hooks";
import { apiMessage } from "./statusColor";
import type { PurchaseOrder, Receipt, ReceiptInput } from "./types";

const lineSchema = z.object({
  poLineId: z.string(), itemId: z.string().min(1, "Select an item"), qty: z.string(), uom: z.string(), binId: z.string(),
  inventoryClass: z.enum(["RAW", "PACKAGING"]), lotNo: z.string(), manufacturedAt: z.string(), expiresAt: z.string(), serials: z.string(),
});
const schema = z.object({
  warehouseId: z.string().min(1, "Select a warehouse"),
  supplierId: z.string(),
  deliveryNoteNo: z.string().max(60, "At most 60 characters"),
  lines: z.array(lineSchema).min(1, "Add at least one line"),
});
type Values = z.infer<typeof schema>;
type LineValues = Values["lines"][number];
const emptyLine: LineValues = { poLineId: "", itemId: "", qty: "", uom: "", binId: "", inventoryClass: "RAW", lotNo: "", manufacturedAt: "", expiresAt: "", serials: "" };
const serialList = (t: string) => t.split(/\r?\n|,/).map((s) => s.trim()).filter(Boolean);
const date = (s: string) => (s ? `${s}T00:00:00.000Z` : null);

function lineChecks(v: Values, hasPo: boolean, items: Item[], ctx: z.RefinementCtx) {
  if (!hasPo && !v.supplierId) ctx.addIssue({ code: "custom", path: ["supplierId"], message: "Select a supplier" });
  v.lines.forEach((l, i) => {
    const fail = (field: string, message: string) => ctx.addIssue({ code: "custom", path: ["lines", i, field], message });
    const q = l.qty.trim() === "" ? NaN : Number(l.qty);
    if (Number.isNaN(q)) fail("qty", "Enter a quantity");
    else if (q <= 0) fail("qty", "Quantity must be greater than zero");
    const item = items.find((x) => x.id === l.itemId);
    if (!item) return;
    if (item.isLotTracked && !l.lotNo.trim()) fail("lotNo", "Lot number is required");
    // Serial counts are compared with the quantity only when it is in the item's base unit; otherwise the server converts and checks.
    if (item.isSerialTracked && !Number.isNaN(q) && q > 0 && (l.uom === "" || l.uom === item.baseUom)) {
      if (!Number.isInteger(q)) fail("qty", "Quantity must be a whole number for serial tracked items");
      else if (serialList(l.serials).length !== q) fail("serials", `Enter ${q} serial numbers (one per line)`);
    }
  });
}

function LineFields({ index, control, items, bins, uoms, errors, hasPo, label, canRemove, onRemove, setUom }: {
  index: number; control: Control<Values>; items: Item[]; bins: { id: string; code: string }[]; uoms: { code: string }[];
  errors: Partial<Record<keyof LineValues, { message?: string }>> | undefined; hasPo: boolean; label: string; canRemove: boolean; onRemove: () => void; setUom: (u: string) => void;
}) {
  const itemId = useWatch({ control, name: `lines.${index}.itemId` });
  const item = items.find((i) => i.id === itemId);
  return (
    <Paper variant="outlined" role="group" aria-label={label} sx={{ p: 2 }}>
      <Stack spacing={2}>
        <Stack direction="row" spacing={1} sx={{ alignItems: "flex-start" }}>
          {hasPo ? (
            <Typography sx={{ flex: 1, pt: 1 }}>{item ? `${item.code} – ${item.name}` : ""}</Typography>
          ) : (
            <Controller name={`lines.${index}.itemId`} control={control} render={({ field }) => (
              <TextField select label="Item" {...field} fullWidth error={!!errors?.itemId} helperText={errors?.itemId?.message}
                onChange={(e) => { field.onChange(e.target.value); const it = items.find((x) => x.id === e.target.value); if (it) setUom(it.baseUom); }}>
                {items.map((i) => <MenuItem key={i.id} value={i.id}>{i.code} – {i.name}</MenuItem>)}
              </TextField>
            )} />
          )}
          {canRemove && <IconButton aria-label={`Remove ${label}`} onClick={onRemove}><DeleteIcon /></IconButton>}
        </Stack>
        <Stack direction={{ xs: "column", sm: "row" }} spacing={2}>
          <Controller name={`lines.${index}.qty`} control={control} render={({ field }) => (
            <TextField label="Quantity" type="number" {...field} error={!!errors?.qty} helperText={errors?.qty?.message} />
          )} />
          <Controller name={`lines.${index}.uom`} control={control} render={({ field }) => (
            <TextField select label="Unit" {...field} sx={{ minWidth: 110 }}>{uoms.map((u) => <MenuItem key={u.code} value={u.code}>{u.code}</MenuItem>)}</TextField>
          )} />
          <Controller name={`lines.${index}.binId`} control={control} render={({ field }) => (
            <TextField select label="Bin" {...field} sx={{ minWidth: 140 }}>
              <MenuItem value="">No bin</MenuItem>
              {bins.map((b) => <MenuItem key={b.id} value={b.id}>{b.code}</MenuItem>)}
            </TextField>
          )} />
          <Controller name={`lines.${index}.inventoryClass`} control={control} render={({ field }) => (
            <TextField select label="Class" {...field} sx={{ minWidth: 130 }}>
              <MenuItem value="RAW">Raw</MenuItem>
              <MenuItem value="PACKAGING">Packaging</MenuItem>
            </TextField>
          )} />
        </Stack>
        {item?.isLotTracked && (
          <Stack direction={{ xs: "column", sm: "row" }} spacing={2}>
            <Controller name={`lines.${index}.lotNo`} control={control} render={({ field }) => (
              <TextField label="Lot number" {...field} error={!!errors?.lotNo} helperText={errors?.lotNo?.message} />
            )} />
            <Controller name={`lines.${index}.manufacturedAt`} control={control} render={({ field }) => (
              <TextField label="Manufactured on" type="date" {...field} slotProps={{ inputLabel: { shrink: true } }} />
            )} />
            <Controller name={`lines.${index}.expiresAt`} control={control} render={({ field }) => (
              <TextField label="Expires on" type="date" {...field} slotProps={{ inputLabel: { shrink: true } }} />
            )} />
          </Stack>
        )}
        {item?.isSerialTracked && (
          <Controller name={`lines.${index}.serials`} control={control} render={({ field }) => (
            <TextField label="Serial numbers" multiline minRows={2} {...field} error={!!errors?.serials} helperText={errors?.serials?.message ?? "One per line"} />
          )} />
        )}
      </Stack>
    </Paper>
  );
}

function ReceiptForm({ po, receipt, items, uoms }: { po: PurchaseOrder | null; receipt?: Receipt; items: Item[]; uoms: { code: string }[] }) {
  const navigate = useNavigate();
  const editing = !!receipt;
  const hasPo = !!po;
  const warehouses = useQuery({ queryKey: ["all-warehouses"], queryFn: orgApi.warehouses });
  const suppliers = useSuppliers(true);
  const create = useCreateReceipt();
  const update = useUpdateReceipt(receipt?.id ?? "");
  const [serverError, setServerError] = useState<string | null>(null);
  const resolver = useMemo(() => zodResolver(schema.superRefine((v, ctx) => lineChecks(v, hasPo, items, ctx))), [hasPo, items]);

  const defaults: Values = useMemo(() => {
    if (receipt) {
      return {
        warehouseId: receipt.warehouseId, supplierId: receipt.supplierId, deliveryNoteNo: receipt.deliveryNoteNo ?? "",
        lines: receipt.lines.map((l) => ({
          poLineId: l.poLineId ?? "", itemId: l.itemId, qty: String(l.qty), uom: l.uom, binId: l.binId ?? "", inventoryClass: l.inventoryClass, lotNo: l.lotNo ?? "",
          manufacturedAt: l.manufacturedAt?.slice(0, 10) ?? "", expiresAt: l.expiresAt?.slice(0, 10) ?? "", serials: l.serials.join("\n"),
        })),
      };
    }
    if (po) {
      return {
        warehouseId: "", supplierId: po.supplierId, deliveryNoteNo: "",
        lines: po.lines.filter((l) => l.qty - l.receivedQty > 0).map((l) => ({ ...emptyLine, poLineId: l.id, itemId: l.itemId, qty: String(Math.round((l.qty - l.receivedQty) * 10000) / 10000), uom: l.uom })),
      };
    }
    return { warehouseId: "", supplierId: "", deliveryNoteNo: "", lines: [{ ...emptyLine }] };
  }, [po, receipt]);

  const { control, register, handleSubmit, setValue, formState: { errors } } = useForm<Values>({ resolver, defaultValues: defaults });
  const { fields, append, remove } = useFieldArray({ control, name: "lines" });
  const warehouseId = useWatch({ control, name: "warehouseId" });
  const bins = useQuery({ queryKey: ["bins", warehouseId], queryFn: () => orgApi.bins(warehouseId), enabled: !!warehouseId });
  const factoryId = po?.factoryId ?? receipt?.factoryId;
  const warehouseChoices = (warehouses.data ?? []).filter((w) => !factoryId || w.factoryId === factoryId);

  const submit = handleSubmit(async (v) => {
    setServerError(null);
    const payload: ReceiptInput = {
      warehouseId: v.warehouseId, poId: po?.id ?? receipt?.poId ?? null, supplierId: hasPo ? null : v.supplierId, deliveryNoteNo: v.deliveryNoteNo.trim() || null,
      lines: v.lines.map((l) => {
        const item = items.find((i) => i.id === l.itemId);
        return {
          poLineId: l.poLineId || null, itemId: l.itemId, binId: l.binId || null, qty: Number(l.qty), uom: l.uom || item?.baseUom || "", inventoryClass: l.inventoryClass,
          lotNo: item?.isLotTracked ? l.lotNo.trim() : null, manufacturedAt: item?.isLotTracked ? date(l.manufacturedAt) : null, expiresAt: item?.isLotTracked ? date(l.expiresAt) : null,
          serials: item?.isSerialTracked ? serialList(l.serials) : [],
        };
      }),
    };
    try {
      const saved = receipt ? await update.mutateAsync(payload) : await create.mutateAsync(payload);
      void navigate(`/procurement/receipts/${saved.id}`);
    } catch (e) {
      setServerError(apiMessage(e, "Could not save the goods receipt"));
    }
  });

  return (
    <Box component="form" onSubmit={submit} noValidate>
      <Link component={RouterLink} to="/procurement/receipts">← Goods receipts</Link>
      <Typography variant="h5" sx={{ my: 1 }}>{editing ? `Edit ${receipt.no}` : "New goods receipt"}</Typography>
      {po && <Typography color="text.secondary" sx={{ mb: 2 }}>Against purchase order {po.no} · supplier {po.supplierCode}</Typography>}
      <Stack spacing={2}>
        {serverError && <Alert severity="error">{serverError}</Alert>}
        <Stack direction={{ xs: "column", sm: "row" }} spacing={2}>
          <Controller name="warehouseId" control={control} render={({ field }) => (
            <TextField select label="Warehouse" {...field} fullWidth disabled={editing} error={!!errors.warehouseId} helperText={errors.warehouseId?.message}>
              {warehouseChoices.map((w) => <MenuItem key={w.id} value={w.id}>{w.code} – {w.name}</MenuItem>)}
            </TextField>
          )} />
          {!hasPo && (
            <Controller name="supplierId" control={control} render={({ field }) => (
              <TextField select label="Supplier" {...field} fullWidth error={!!errors.supplierId} helperText={errors.supplierId?.message}>
                {(suppliers.data ?? []).map((s) => <MenuItem key={s.id} value={s.id}>{s.code} – {s.name}</MenuItem>)}
              </TextField>
            )} />
          )}
          <TextField label="Delivery note" {...register("deliveryNoteNo")} fullWidth error={!!errors.deliveryNoteNo} helperText={errors.deliveryNoteNo?.message} />
        </Stack>
        {fields.length === 0 && <Alert severity="info">Nothing is left to receive on this purchase order.</Alert>}
        {fields.map((f, i) => {
          const itemCode = items.find((x) => x.id === f.itemId)?.code;
          return (
            <LineFields key={f.id} index={i} control={control} items={items} bins={bins.data ?? []} uoms={uoms} hasPo={hasPo} label={`Line ${i + 1}${itemCode ? ` ${itemCode}` : ""}`}
              errors={errors.lines?.[i] as never} canRemove={fields.length > 1} onRemove={() => remove(i)} setUom={(u) => setValue(`lines.${i}.uom`, u)} />
          );
        })}
        {errors.lines?.message && <Typography color="error">{errors.lines.message}</Typography>}
        {!hasPo && <Box><Button onClick={() => append({ ...emptyLine })}>Add line</Button></Box>}
        <Box><Button type="submit" variant="contained" disabled={create.isPending || update.isPending || fields.length === 0}>Save draft</Button></Box>
      </Stack>
    </Box>
  );
}

export default function ReceiptFormPage() {
  const { id } = useParams();
  const [params] = useSearchParams();
  const existing = useQuery({ queryKey: ["receipt", id], queryFn: () => procurementApi.receipt(id!), enabled: !!id });
  const poId = id ? existing.data?.poId ?? null : params.get("poId");
  const po = useQuery({ queryKey: ["purchase-order", poId], queryFn: () => procurementApi.purchaseOrder(poId!), enabled: !!poId });
  const itemsQuery = useQuery({ queryKey: ["items", {}], queryFn: () => itemsApi.list({}) });
  const uoms = useQuery({ queryKey: ["uoms"], queryFn: itemsApi.uoms });

  const loading = itemsQuery.isLoading || uoms.isLoading || (!!id && existing.isLoading) || (!!poId && po.isLoading);
  if (loading) return <PageSkeleton />;
  if ((!!id && existing.isError) || (!!poId && po.isError)) return <Alert severity="warning">The purchase order or receipt could not be loaded, or you have no access to it.</Alert>;
  return <ReceiptForm key={`${id ?? "new"}-${poId ?? ""}`} po={po.data ?? null} receipt={existing.data} items={itemsQuery.data ?? []} uoms={uoms.data ?? []} />;
}
