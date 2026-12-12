import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { enqueueSnackbar } from "notistack";
import { bomApi } from "./api";
import type { BomContentInput, BomListParams } from "./types";

export const useBoms = (params: BomListParams) => useQuery({ queryKey: ["boms", params], queryFn: () => bomApi.list(params) });
export const useBom = (id: string) => useQuery({ queryKey: ["bom", id], queryFn: () => bomApi.get(id) });
export const useBomVersion = (id: string, no: number | null) =>
  useQuery({ queryKey: ["bom-version", id, no], queryFn: () => bomApi.version(id, no as number), enabled: no !== null });
export const useBomDiff = (id: string, from: number | null, to: number | null) =>
  useQuery({ queryKey: ["bom-diff", id, from, to], queryFn: () => bomApi.diff(id, from as number, to as number), enabled: from !== null && to !== null && from !== to });

function refresh(qc: ReturnType<typeof useQueryClient>, id?: string) {
  void qc.invalidateQueries({ queryKey: ["boms"] });
  if (id) {
    void qc.invalidateQueries({ queryKey: ["bom", id] });
    void qc.invalidateQueries({ queryKey: ["bom-version", id] });
    void qc.invalidateQueries({ queryKey: ["bom-diff", id] });
  }
}

export function useCreateBom() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: ({ itemId, content }: { itemId: string; content: BomContentInput }) => bomApi.create(itemId, content),
    onSuccess: () => { refresh(qc); enqueueSnackbar("BOM created", { variant: "success" }); },
  });
}

export function useUpdateBomVersion(id: string, no: number) {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (content: BomContentInput) => bomApi.update(id, no, content),
    onSuccess: () => { refresh(qc, id); enqueueSnackbar("Draft saved", { variant: "success" }); },
  });
}

export function useNewBomVersion(id: string) {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: () => bomApi.newVersion(id),
    onSuccess: () => { refresh(qc, id); enqueueSnackbar("New draft version created", { variant: "success" }); },
  });
}

export type BomAction =
  | { kind: "submit" } | { kind: "discard" } | { kind: "approve"; note?: string } | { kind: "reject"; note: string } | { kind: "retire"; note?: string };

const DONE: Record<BomAction["kind"], string> = {
  submit: "submitted for review", discard: "discarded", approve: "approved", reject: "rejected and returned to draft", retire: "retired",
};

export function useBomAction(id: string, no: number) {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (a: BomAction) => {
      switch (a.kind) {
        case "submit": return bomApi.submit(id, no);
        case "discard": return bomApi.discard(id, no);
        case "approve": return bomApi.approve(id, no, a.note);
        case "reject": return bomApi.reject(id, no, a.note);
        case "retire": return bomApi.retire(id, no, a.note);
      }
    },
    onSuccess: (_d, a) => { refresh(qc, id); enqueueSnackbar(`Version ${no} ${DONE[a.kind]}`, { variant: "success" }); },
  });
}
