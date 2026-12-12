import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { enqueueSnackbar } from "notistack";
import { palletsApi } from "./api";
import type { PalletContentInput, PalletInput, PalletListParams, PutawayListParams } from "./types";

export const usePallets = (params: PalletListParams) => useQuery({ queryKey: ["pallets", params], queryFn: () => palletsApi.pallets(params) });
export const usePallet = (id: string) => useQuery({ queryKey: ["pallet", id], queryFn: () => palletsApi.pallet(id) });

function refreshPallet(qc: ReturnType<typeof useQueryClient>, id?: string) {
  void qc.invalidateQueries({ queryKey: ["pallets"] });
  if (id) void qc.invalidateQueries({ queryKey: ["pallet", id] });
}

export function useCreatePallet() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (v: { input: PalletInput; key?: string }) => palletsApi.createPallet(v.input, v.key),
    onSuccess: () => { refreshPallet(qc); enqueueSnackbar("Pallet created", { variant: "success" }); },
  });
}

export function useReplaceContents(id: string) {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (lines: PalletContentInput[]) => palletsApi.replaceContents(id, lines),
    onSuccess: () => { refreshPallet(qc, id); enqueueSnackbar("Pallet contents saved", { variant: "success" }); },
  });
}

export function usePalletAction(id: string) {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (kind: "close" | "reopen") => (kind === "close" ? palletsApi.closePallet(id) : palletsApi.reopenPallet(id)),
    onSuccess: (_d, kind) => { refreshPallet(qc, id); enqueueSnackbar(kind === "close" ? "Pallet closed" : "Pallet reopened", { variant: "success" }); },
  });
}

export function usePrintLabel(id: string) {
  return useMutation({ mutationFn: (v: { copies: number; key: string }) => palletsApi.printLabel(id, v.copies, v.key) });
}

export const usePutawayTasks = (params: PutawayListParams) => useQuery({ queryKey: ["putaway-tasks", params], queryFn: () => palletsApi.putawayTasks(params) });
export const usePutawayTask = (id: string) => useQuery({ queryKey: ["putaway-task", id], queryFn: () => palletsApi.putawayTask(id) });

function refreshPutaway(qc: ReturnType<typeof useQueryClient>, id?: string) {
  void qc.invalidateQueries({ queryKey: ["putaway-tasks"] });
  if (id) void qc.invalidateQueries({ queryKey: ["putaway-task", id] });
  void qc.invalidateQueries({ queryKey: ["pallets"] });
  void qc.invalidateQueries({ queryKey: ["pallet"] });
  void qc.invalidateQueries({ queryKey: ["stock"] });
  void qc.invalidateQueries({ queryKey: ["ledger"] });
}

export function useCreatePutaway() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (v: { palletId: string; toBinId: string; key?: string }) => palletsApi.createPutaway({ palletId: v.palletId, toBinId: v.toBinId }, v.key),
    onSuccess: () => { refreshPutaway(qc); enqueueSnackbar("Putaway task created", { variant: "success" }); },
  });
}

export type PutawayAction = { kind: "complete"; key: string } | { kind: "cancel" };

export function usePutawayAction(id: string) {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (a: PutawayAction) => (a.kind === "complete" ? palletsApi.completePutaway(id, a.key) : palletsApi.cancelPutaway(id)),
    onSuccess: (_d, a) => { refreshPutaway(qc, id); enqueueSnackbar(a.kind === "complete" ? "Putaway completed" : "Putaway cancelled", { variant: "success" }); },
  });
}
