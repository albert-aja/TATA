import { apiClient } from "../../lib/apiClient";
import type { Routing, RoutingContentInput, RoutingListParams, RoutingSummary, RoutingVersion, WorkstationRow } from "./types";

const base = "/api/v1/routings";

export const routingApi = {
  list: (params: RoutingListParams = {}) => apiClient.get<RoutingSummary[]>(base, { params }).then((r) => r.data),
  get: (id: string) => apiClient.get<Routing>(`${base}/${id}`).then((r) => r.data),
  version: (id: string, no: number) => apiClient.get<RoutingVersion>(`${base}/${id}/versions/${no}`).then((r) => r.data),
  workstations: (factoryId: string) => apiClient.get<WorkstationRow[]>(`${base}/workstations`, { params: { factoryId } }).then((r) => r.data),
  create: (itemId: string, content: RoutingContentInput) => apiClient.post<RoutingVersion>(base, { itemId, content }).then((r) => r.data),
  newVersion: (id: string) => apiClient.post<RoutingVersion>(`${base}/${id}/versions`).then((r) => r.data),
  update: (id: string, no: number, content: RoutingContentInput) => apiClient.put<RoutingVersion>(`${base}/${id}/versions/${no}`, content).then((r) => r.data),
  discard: (id: string, no: number) => apiClient.delete(`${base}/${id}/versions/${no}`).then(() => undefined),
  submit: (id: string, no: number) => apiClient.post<RoutingVersion>(`${base}/${id}/versions/${no}/submit`).then((r) => r.data),
  approve: (id: string, no: number, note?: string) => apiClient.post<RoutingVersion>(`${base}/${id}/versions/${no}/approve`, { note }).then((r) => r.data),
  reject: (id: string, no: number, note: string) => apiClient.post<RoutingVersion>(`${base}/${id}/versions/${no}/reject`, { note }).then((r) => r.data),
  retire: (id: string, no: number, note?: string) => apiClient.post<RoutingVersion>(`${base}/${id}/versions/${no}/retire`, { note }).then((r) => r.data),
  assign: (id: string, no: number, seq: number, factoryId: string, workstationId: string) =>
    apiClient.put<RoutingVersion>(`${base}/${id}/versions/${no}/operations/${seq}/assignments/${factoryId}`, { workstationId }).then((r) => r.data),
  unassign: (id: string, no: number, seq: number, factoryId: string) =>
    apiClient.delete<RoutingVersion>(`${base}/${id}/versions/${no}/operations/${seq}/assignments/${factoryId}`).then((r) => r.data),
};
