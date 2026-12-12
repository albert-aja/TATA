import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { enqueueSnackbar } from "notistack";
import { procurementApi } from "./api";
import type { PoInput, PoListParams, ReceiptInput, ReceiptListParams, SupplierInput, SupplierUpdate } from "./types";

export const useSuppliers = (active?: boolean) => useQuery({ queryKey: ["suppliers", active ?? "all"], queryFn: () => procurementApi.suppliers(active) });

export function useCreateSupplier() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (input: SupplierInput) => procurementApi.createSupplier(input),
    onSuccess: () => { void qc.invalidateQueries({ queryKey: ["suppliers"] }); enqueueSnackbar("Supplier created", { variant: "success" }); },
  });
}

export function useUpdateSupplier(id: string) {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (input: SupplierUpdate) => procurementApi.updateSupplier(id, input),
    onSuccess: () => { void qc.invalidateQueries({ queryKey: ["suppliers"] }); enqueueSnackbar("Supplier saved", { variant: "success" }); },
  });
}

export function useSetSupplierActive() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (v: { id: string; active: boolean }) => procurementApi.setSupplierActive(v.id, v.active),
    onSuccess: (_d, v) => { void qc.invalidateQueries({ queryKey: ["suppliers"] }); enqueueSnackbar(v.active ? "Supplier activated" : "Supplier deactivated", { variant: "success" }); },
  });
}

export const usePurchaseOrders = (params: PoListParams) => useQuery({ queryKey: ["purchase-orders", params], queryFn: () => procurementApi.purchaseOrders(params) });
export const usePurchaseOrder = (id: string) => useQuery({ queryKey: ["purchase-order", id], queryFn: () => procurementApi.purchaseOrder(id) });

function refreshPo(qc: ReturnType<typeof useQueryClient>, id?: string) {
  void qc.invalidateQueries({ queryKey: ["purchase-orders"] });
  if (id) void qc.invalidateQueries({ queryKey: ["purchase-order", id] });
}

export function useCreatePo() {
  const qc = useQueryClient();
  return useMutation({ mutationFn: (input: PoInput) => procurementApi.createPo(input), onSuccess: () => { refreshPo(qc); enqueueSnackbar("Purchase order created", { variant: "success" }); } });
}

export function useUpdatePo(id: string) {
  const qc = useQueryClient();
  return useMutation({ mutationFn: (input: PoInput) => procurementApi.updatePo(id, input), onSuccess: () => { refreshPo(qc, id); enqueueSnackbar("Purchase order saved", { variant: "success" }); } });
}

export type PoAction = { kind: "submit" } | { kind: "cancel" } | { kind: "close" } | { kind: "approve"; note?: string } | { kind: "reject"; note: string };
const PO_DONE: Record<PoAction["kind"], string> = { submit: "submitted", cancel: "cancelled", close: "closed", approve: "approved", reject: "rejected" };

export function usePoAction(id: string) {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (a: PoAction) => {
      switch (a.kind) {
        case "submit": return procurementApi.poSubmit(id);
        case "cancel": return procurementApi.poCancel(id);
        case "close": return procurementApi.poClose(id);
        case "approve": return procurementApi.poApprove(id, a.note);
        case "reject": return procurementApi.poReject(id, a.note);
      }
    },
    onSuccess: (_d, a) => { refreshPo(qc, id); enqueueSnackbar(`Purchase order ${PO_DONE[a.kind]}`, { variant: "success" }); },
  });
}

export const useReceipts = (params: ReceiptListParams) => useQuery({ queryKey: ["receipts", params], queryFn: () => procurementApi.receipts(params) });
export const useReceipt = (id: string) => useQuery({ queryKey: ["receipt", id], queryFn: () => procurementApi.receipt(id) });

function refreshReceipt(qc: ReturnType<typeof useQueryClient>, id?: string) {
  void qc.invalidateQueries({ queryKey: ["receipts"] });
  if (id) void qc.invalidateQueries({ queryKey: ["receipt", id] });
  void qc.invalidateQueries({ queryKey: ["purchase-orders"] });
  void qc.invalidateQueries({ queryKey: ["purchase-order"] });
  void qc.invalidateQueries({ queryKey: ["po-receiving"] });
  void qc.invalidateQueries({ queryKey: ["stock"] });
  void qc.invalidateQueries({ queryKey: ["ledger"] });
}

export function useCreateReceipt() {
  const qc = useQueryClient();
  return useMutation({ mutationFn: (input: ReceiptInput) => procurementApi.createReceipt(input), onSuccess: () => { refreshReceipt(qc); enqueueSnackbar("Goods receipt created", { variant: "success" }); } });
}

export function useUpdateReceipt(id: string) {
  const qc = useQueryClient();
  return useMutation({ mutationFn: (input: ReceiptInput) => procurementApi.updateReceipt(id, input), onSuccess: () => { refreshReceipt(qc, id); enqueueSnackbar("Goods receipt saved", { variant: "success" }); } });
}

export type ReceiptAction = { kind: "post"; key: string } | { kind: "cancel" };

export function useReceiptAction(id: string) {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (a: ReceiptAction) => (a.kind === "post" ? procurementApi.postReceipt(id, a.key) : procurementApi.cancelReceipt(id)),
    onSuccess: (_d, a) => { refreshReceipt(qc, id); enqueueSnackbar(a.kind === "post" ? "Goods receipt posted" : "Goods receipt cancelled", { variant: "success" }); },
  });
}
