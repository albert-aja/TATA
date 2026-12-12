import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { enqueueSnackbar } from "notistack";
import { woApi } from "./api";
import type { DefectInput, ExecKind, OutputInput, ReserveInput, UseLinesInput, WarehouseLinesInput, WorkOrderInput, WorkOrderListParams } from "./types";

export const useWorkOrders = (params: WorkOrderListParams) => useQuery({ queryKey: ["work-orders", params], queryFn: () => woApi.list(params) });
export const useWorkOrder = (id: string) => useQuery({ queryKey: ["work-order", id], queryFn: () => woApi.get(id) });

function refresh(qc: ReturnType<typeof useQueryClient>, id?: string) {
  void qc.invalidateQueries({ queryKey: ["work-orders"] });
  if (id) {
    void qc.invalidateQueries({ queryKey: ["work-order", id] });
    void qc.invalidateQueries({ queryKey: ["work-order-reservations", id] });
    void qc.invalidateQueries({ queryKey: ["work-order-defects", id] });
  }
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

export type WoAction =
  | { kind: "release" }
  | { kind: "start"; key: string }
  | { kind: "complete" }
  | { kind: "resume" }
  | { kind: "hold"; reason: string }
  | { kind: "cancel"; reason: string }
  | { kind: "reserve"; body?: ReserveInput }
  | { kind: "releaseReservations"; reason?: string };

const DONE: Record<WoAction["kind"], string> = {
  release: "released",
  start: "started",
  complete: "completed",
  resume: "resumed",
  hold: "put on hold",
  cancel: "cancelled",
  reserve: "reserved material",
  releaseReservations: "released reservations",
};

export function useWorkOrderAction(id: string) {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: async (a: WoAction) => {
      switch (a.kind) {
        case "release": return woApi.release(id);
        case "start": return woApi.start(id, a.key);
        case "complete": return woApi.complete(id);
        case "resume": return woApi.resume(id);
        case "hold": return woApi.hold(id, a.reason);
        case "cancel": return woApi.cancel(id, a.reason);
        case "reserve": return woApi.reserve(id, a.body);
        case "releaseReservations": return woApi.releaseReservations(id, a.reason);
      }
    },
    onSuccess: (_d, a) => {
      refresh(qc, id);
      void qc.invalidateQueries({ queryKey: ["stock"] });
      enqueueSnackbar(a.kind === "reserve" || a.kind === "releaseReservations" ? `Work order: ${DONE[a.kind]}` : `Work order ${DONE[a.kind]}`, { variant: "success" });
    },
  });
}

export const useMovements = (id: string) => useQuery({ queryKey: ["work-order-movements", id], queryFn: () => woApi.movements(id) });
export const useGenealogy = (id: string) => useQuery({ queryKey: ["work-order-genealogy", id], queryFn: () => woApi.genealogy(id) });
export const useReservations = (id: string) => useQuery({ queryKey: ["work-order-reservations", id], queryFn: () => woApi.reservations(id) });
export const useDefects = (id: string) => useQuery({ queryKey: ["work-order-defects", id], queryFn: () => woApi.defects(id) });

const EXEC_DONE: Record<ExecKind, string> = { issues: "Material issued", returns: "Material returned", consumptions: "Consumption recorded", scraps: "Scrap recorded", outputs: "Output recorded" };

/** One mutation per execution call. The caller supplies the Idempotency-Key so a retry after a network failure reuses it. */
export function useExecute(id: string) {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: ({ kind, key, body }: { kind: ExecKind; key: string; body: WarehouseLinesInput | UseLinesInput | OutputInput }) => woApi.execute(id, kind, key, body),
    onSuccess: (res, v) => {
      refresh(qc, id);
      void qc.invalidateQueries({ queryKey: ["work-order-movements", id] });
      void qc.invalidateQueries({ queryKey: ["work-order-genealogy", id] });
      void qc.invalidateQueries({ queryKey: ["stock"] });
      void qc.invalidateQueries({ queryKey: ["ledger"] });
      enqueueSnackbar(res.duplicate ? `${EXEC_DONE[v.kind]} (already recorded)` : EXEC_DONE[v.kind], { variant: "success" });
    },
  });
}

export function useRecordDefect(id: string) {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: ({ key, body }: { key: string; body: DefectInput }) => woApi.recordDefect(id, key, body),
    onSuccess: (res) => {
      refresh(qc, id);
      enqueueSnackbar(res.duplicate ? "Defect recorded (already recorded)" : "Defect recorded", { variant: "success" });
    },
  });
}
