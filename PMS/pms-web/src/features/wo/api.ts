import { apiClient } from "../../lib/apiClient";
import type {
  Defect, DefectExecutionResult, DefectInput, ExecKind, ExecutionResult, Genealogy, Movement, OutputInput,
  Reservation, ReservationActionResult, ReserveInput, TraceEntry, TraceParams, UseLinesInput, WarehouseLinesInput,
  WorkOrder, WorkOrderInput, WorkOrderListParams, WorkOrderSummary,
} from "./types";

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
  start: (id: string, key: string) => apiClient.post<WorkOrder>(`${base}/${id}/start`, undefined, { headers: { "Idempotency-Key": key } }).then((r) => r.data),
  complete: (id: string, key?: string) =>
    apiClient.post<WorkOrder>(`${base}/${id}/complete`, undefined, key ? { headers: { "Idempotency-Key": key } } : undefined).then((r) => r.data),
  movements: (id: string) => apiClient.get<Movement[]>(`${base}/${id}/movements`).then((r) => r.data),
  genealogy: (id: string) => apiClient.get<Genealogy>(`${base}/${id}/genealogy`).then((r) => r.data),
  execute: (id: string, kind: ExecKind, key: string, body: WarehouseLinesInput | UseLinesInput | OutputInput) =>
    apiClient.post<ExecutionResult>(`${base}/${id}/${kind}`, body, { headers: { "Idempotency-Key": key } }).then((r) => r.data),
  reservations: (id: string) => apiClient.get<Reservation[]>(`${base}/${id}/reservations`).then((r) => r.data),
  reserve: (id: string, body?: ReserveInput) => apiClient.post<ReservationActionResult>(`${base}/${id}/reservations`, body).then((r) => r.data),
  releaseReservations: (id: string, reason?: string) =>
    apiClient.post<WorkOrder>(`${base}/${id}/reservations/release`, reason ? { reason } : undefined).then((r) => r.data),
  defects: (id: string) => apiClient.get<Defect[]>(`${base}/${id}/defects`).then((r) => r.data),
  recordDefect: (id: string, key: string, body: DefectInput) =>
    apiClient.post<DefectExecutionResult>(`${base}/${id}/defects`, body, { headers: { "Idempotency-Key": key } }).then((r) => r.data),
  trace: (params: TraceParams) => apiClient.get<TraceEntry[]>(`${base}/trace`, { params }).then((r) => r.data),
};
