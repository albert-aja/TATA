import { apiClient } from "../../lib/apiClient";
import type { WorkOrder, WorkOrderInput, WorkOrderListParams, WorkOrderSummary } from "./types";

const base = "/api/v1/work-orders";

export const woApi = {
  list: (params: WorkOrderListParams = {}) => apiClient.get<WorkOrderSummary[]>(base, { params }).then((r) => r.data),
  get: (id: string) => apiClient.get<WorkOrder>(`${base}/${id}`).then((r) => r.data),
  create: (input: WorkOrderInput) => apiClient.post<WorkOrder>(base, input).then((r) => r.data),
  update: (id: string, input: WorkOrderInput) => apiClient.put<WorkOrder>(`${base}/${id}`, input).then((r) => r.data),
  release: (id: string) => apiClient.post<WorkOrder>(`${base}/${id}/release`).then((r) => r.data),
  hold: (id: string, reason: string) => apiClient.post<WorkOrder>(`${base}/${id}/hold`, { reason }).then((r) => r.data),
  resume: (id: string) => apiClient.post<WorkOrder>(`${base}/${id}/resume`).then((r) => r.data),
  cancel: (id: string, reason: string) => apiClient.post<WorkOrder>(`${base}/${id}/cancel`, { reason }).then((r) => r.data),
};
