import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { enqueueSnackbar } from "notistack";
import { staffApi } from "./api";
import type { GrantInput, StaffInput } from "./types";

export const useStaff = () => useQuery({ queryKey: ["staff"], queryFn: staffApi.list });
export const useGrants = (staffId: string, enabled: boolean) =>
  useQuery({ queryKey: ["grants", staffId], queryFn: () => staffApi.grants(staffId), enabled });

export function useCreateStaff() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (input: StaffInput) => staffApi.create(input),
    onSuccess: () => { void qc.invalidateQueries({ queryKey: ["staff"] }); enqueueSnackbar("Staff profile created", { variant: "success" }); },
  });
}

export function useSetStaffActive() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: ({ id, active }: { id: string; active: boolean }) => (active ? staffApi.activate(id) : staffApi.deactivate(id)),
    onSuccess: (_d, v) => { void qc.invalidateQueries({ queryKey: ["staff"] }); enqueueSnackbar(v.active ? "Profile activated" : "Profile deactivated", { variant: "success" }); },
  });
}

export function useCreateGrant(staffId: string) {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (input: GrantInput) => staffApi.createGrant(staffId, input),
    onSuccess: () => { void qc.invalidateQueries({ queryKey: ["grants", staffId] }); enqueueSnackbar("Grant added", { variant: "success" }); },
  });
}

export function useRevokeGrant(staffId: string) {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (grantId: string) => staffApi.revokeGrant(staffId, grantId),
    onSuccess: () => { void qc.invalidateQueries({ queryKey: ["grants", staffId] }); enqueueSnackbar("Grant revoked", { variant: "success" }); },
  });
}
