import { apiClient } from "../../lib/apiClient";
import type {
  Adjustment, AdjustmentInput, AdjustmentListParams, AdjustmentSummary, LedgerParams, LedgerRow, Mismatch, StockParams, StockRow,
} from "./types";

export const inventoryApi = {
  stock: (params: StockParams = {}) => apiClient.get<StockRow[]>("/api/v1/stock", { params }).then((r) => r.data),
  ledger: (params: LedgerParams = {}) => apiClient.get<LedgerRow[]>("/api/v1/stock/ledger", { params }).then((r) => r.data),
  reconcile: (factoryId: string) => apiClient.get<Mismatch[]>("/api/v1/stock/reconcile", { params: { factoryId } }).then((r) => r.data),

  adjustments: (params: AdjustmentListParams = {}) => apiClient.get<AdjustmentSummary[]>("/api/v1/adjustments", { params }).then((r) => r.data),
  adjustment: (id: string) => apiClient.get<Adjustment>(`/api/v1/adjustments/${id}`).then((r) => r.data),
  createAdjustment: (input: AdjustmentInput) => apiClient.post<Adjustment>("/api/v1/adjustments", input).then((r) => r.data),
  updateAdjustment: (id: string, input: AdjustmentInput) => apiClient.put<Adjustment>(`/api/v1/adjustments/${id}`, input).then((r) => r.data),
  submit: (id: string) => apiClient.post<Adjustment>(`/api/v1/adjustments/${id}/submit`).then((r) => r.data),
  approve: (id: string, note?: string) => apiClient.post<Adjustment>(`/api/v1/adjustments/${id}/approve`, { note }).then((r) => r.data),
  reject: (id: string, note: string) => apiClient.post<Adjustment>(`/api/v1/adjustments/${id}/reject`, { note }).then((r) => r.data),
  cancel: (id: string) => apiClient.post<Adjustment>(`/api/v1/adjustments/${id}/cancel`).then((r) => r.data),
};
