import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { enqueueSnackbar } from "notistack";
import { inventoryApi } from "./api";
import type { AdjustmentInput, AdjustmentListParams, LedgerParams, StockParams } from "./types";

export const useStock = (params: StockParams) => useQuery({ queryKey: ["stock", params], queryFn: () => inventoryApi.stock(params) });
export const useLedger = (params: LedgerParams) => useQuery({ queryKey: ["ledger", params], queryFn: () => inventoryApi.ledger(params) });

export const useAdjustments = (params: AdjustmentListParams) => useQuery({ queryKey: ["adjustments", params], queryFn: () => inventoryApi.adjustments(params) });
export const useAdjustment = (id: string) => useQuery({ queryKey: ["adjustment", id], queryFn: () => inventoryApi.adjustment(id) });

function refresh(qc: ReturnType<typeof useQueryClient>, id?: string) {
  void qc.invalidateQueries({ queryKey: ["adjustments"] });
  if (id) void qc.invalidateQueries({ queryKey: ["adjustment", id] });
  void qc.invalidateQueries({ queryKey: ["stock"] });
  void qc.invalidateQueries({ queryKey: ["ledger"] });
}

export function useCreateAdjustment() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (input: AdjustmentInput) => inventoryApi.createAdjustment(input),
    onSuccess: () => { refresh(qc); enqueueSnackbar("Adjustment created", { variant: "success" }); },
  });
}

export function useUpdateAdjustment(id: string) {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (input: AdjustmentInput) => inventoryApi.updateAdjustment(id, input),
    onSuccess: () => { refresh(qc, id); enqueueSnackbar("Adjustment saved", { variant: "success" }); },
  });
}

export type AdjustmentAction = { kind: "submit" } | { kind: "cancel" } | { kind: "approve"; note?: string } | { kind: "reject"; note: string };

export function useAdjustmentAction(id: string) {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (a: AdjustmentAction) => {
      switch (a.kind) {
        case "submit": return inventoryApi.submit(id);
        case "cancel": return inventoryApi.cancel(id);
        case "approve": return inventoryApi.approve(id, a.note);
        case "reject": return inventoryApi.reject(id, a.note);
      }
    },
    onSuccess: (_d, a) => { refresh(qc, id); enqueueSnackbar(`Adjustment ${a.kind === "approve" ? "approved and posted" : a.kind === "reject" ? "rejected" : a.kind === "submit" ? "submitted" : "cancelled"}`, { variant: "success" }); },
  });
}
