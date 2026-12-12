import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { enqueueSnackbar } from "notistack";
import { routingApi } from "./api";
import type { RoutingContentInput, RoutingListParams } from "./types";

export const useRoutings = (params: RoutingListParams) => useQuery({ queryKey: ["routings", params], queryFn: () => routingApi.list(params) });
export const useRouting = (id: string) => useQuery({ queryKey: ["routing", id], queryFn: () => routingApi.get(id) });
export const useRoutingVersion = (id: string, no: number | null) =>
  useQuery({ queryKey: ["routing-version", id, no], queryFn: () => routingApi.version(id, no as number), enabled: no !== null });
export const useWorkstations = (factoryId: string) =>
  useQuery({ queryKey: ["routing-workstations", factoryId], queryFn: () => routingApi.workstations(factoryId), enabled: factoryId !== "" });

function refresh(qc: ReturnType<typeof useQueryClient>, id?: string) {
  void qc.invalidateQueries({ queryKey: ["routings"] });
  if (id) {
    void qc.invalidateQueries({ queryKey: ["routing", id] });
    void qc.invalidateQueries({ queryKey: ["routing-version", id] });
  }
}

export function useCreateRouting() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: ({ itemId, content }: { itemId: string; content: RoutingContentInput }) => routingApi.create(itemId, content),
    onSuccess: () => { refresh(qc); enqueueSnackbar("Routing created", { variant: "success" }); },
  });
}

export function useUpdateRoutingVersion(id: string, no: number) {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (content: RoutingContentInput) => routingApi.update(id, no, content),
    onSuccess: () => { refresh(qc, id); enqueueSnackbar("Draft saved", { variant: "success" }); },
  });
}

export function useNewRoutingVersion(id: string) {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: () => routingApi.newVersion(id),
    onSuccess: () => { refresh(qc, id); enqueueSnackbar("New draft version created", { variant: "success" }); },
  });
}

export type RoutingAction =
  | { kind: "submit" } | { kind: "discard" } | { kind: "approve"; note?: string } | { kind: "reject"; note: string } | { kind: "retire"; note?: string };

const DONE: Record<RoutingAction["kind"], string> = {
  submit: "submitted for review", discard: "discarded", approve: "approved", reject: "rejected and returned to draft", retire: "retired",
};

export function useRoutingAction(id: string, no: number) {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (a: RoutingAction) => {
      switch (a.kind) {
        case "submit": return routingApi.submit(id, no);
        case "discard": return routingApi.discard(id, no);
        case "approve": return routingApi.approve(id, no, a.note);
        case "reject": return routingApi.reject(id, no, a.note);
        case "retire": return routingApi.retire(id, no, a.note);
      }
    },
    onSuccess: (_d, a) => { refresh(qc, id); enqueueSnackbar(`Version ${no} ${DONE[a.kind]}`, { variant: "success" }); },
  });
}

/** Assign (workstationId set) or clear (null) the workstation of one operation in one factory. */
export function useAssignWorkstation(id: string, no: number) {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: ({ seq, factoryId, workstationId }: { seq: number; factoryId: string; workstationId: string | null }) =>
      workstationId === null ? routingApi.unassign(id, no, seq, factoryId) : routingApi.assign(id, no, seq, factoryId, workstationId),
    onSuccess: () => { refresh(qc, id); enqueueSnackbar("Workstation assignment saved", { variant: "success" }); },
  });
}
