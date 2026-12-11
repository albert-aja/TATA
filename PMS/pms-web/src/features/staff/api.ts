import { apiClient } from "../../lib/apiClient";
import type { GrantInput, GrantRow, StaffInput, StaffMember } from "./types";

export const staffApi = {
  list: () => apiClient.get<StaffMember[]>("/api/v1/staff").then((r) => r.data),
  create: (input: StaffInput) => apiClient.post<StaffMember>("/api/v1/staff", input).then((r) => r.data),
  deactivate: (id: string) => apiClient.post<StaffMember>(`/api/v1/staff/${id}/deactivate`).then((r) => r.data),
  activate: (id: string) => apiClient.post<StaffMember>(`/api/v1/staff/${id}/activate`).then((r) => r.data),
  grants: (id: string) => apiClient.get<GrantRow[]>(`/api/v1/staff/${id}/grants`).then((r) => r.data),
  createGrant: (id: string, input: GrantInput) => apiClient.post<GrantRow>(`/api/v1/staff/${id}/grants`, input).then((r) => r.data),
  revokeGrant: (id: string, grantId: string) => apiClient.delete(`/api/v1/staff/${id}/grants/${grantId}`).then(() => undefined),
};
