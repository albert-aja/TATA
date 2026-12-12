import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { enqueueSnackbar } from "notistack";
import { woApi } from "./api";
import type { WorkOrderInput, WorkOrderListParams } from "./types";

export const useWorkOrders = (params: WorkOrderListParams) => useQuery({ queryKey: ["work-orders", params], queryFn: () => woApi.list(params) });
export const useWorkOrder = (id: string) => useQuery({ queryKey: ["work-order", id], queryFn: () => woApi.get(id) });

function refresh(qc: ReturnType<typeof useQueryClient>, id?: string) {
  void qc.invalidateQueries({ queryKey: ["work-orders"] });
  if (id) void qc.invalidateQueries({ queryKey: ["work-order", id] });
}

export function useCreateWorkOrder() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (input: WorkOrderInput) => woApi.create(input),
    onSuccess: () => { refresh(qc); enqueueSnackbar("Work order created", { variant: "success" }); },
  });
}

export function useUpdateWorkOrder(id: string) {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (input: WorkOrderInput) => woApi.update(id, input),
    onSuccess: () => { refresh(qc, id); enqueueSnackbar("Work order saved", { variant: "success" }); },
  });
}

export type WoAction = { kind: "release" } | { kind: "resume" } | { kind: "hold"; reason: string } | { kind: "cancel"; reason: string };

const DONE: Record<WoAction["kind"], string> = { release: "released", resume: "resumed", hold: "put on hold", cancel: "cancelled" };

export function useWorkOrderAction(id: string) {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (a: WoAction) => {
      switch (a.kind) {
        case "release": return woApi.release(id);
        case "resume": return woApi.resume(id);
        case "hold": return woApi.hold(id, a.reason);
        case "cancel": return woApi.cancel(id, a.reason);
      }
    },
    onSuccess: (_d, a) => { refresh(qc, id); enqueueSnackbar(`Work order ${DONE[a.kind]}`, { variant: "success" }); },
  });
}
