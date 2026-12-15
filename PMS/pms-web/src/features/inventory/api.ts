import { apiClient } from "../../lib/apiClient";
import type {
  Adjustment, AdjustmentInput, AdjustmentListParams, AdjustmentSummary, CreateStockCountInput, LedgerParams, LedgerRow, Mismatch,
  RecordCountLineInput, StockCountDetail, StockCountStatus, StockCountSummary, StockParams, StockRow, TransferDetail,
  TransferRequest, TransferStatus, TransferSummary,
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

  transfers: (params: { status?: TransferStatus; warehouseId?: string } = {}) =>
    apiClient.get<TransferSummary[]>("/api/v1/transfers", { params }).then((r) => r.data),
  transfer: (id: string) => apiClient.get<TransferDetail>(`/api/v1/transfers/${id}`).then((r) => r.data),
  createTransfer: (input: TransferRequest) =>
    apiClient.post<TransferDetail>("/api/v1/transfers", input, {
      headers: { "Idempotency-Key": crypto.randomUUID() },
    }).then((r) => r.data),
  postTransfer: (id: string) =>
    apiClient.post<TransferDetail>(`/api/v1/transfers/${id}/post`, undefined, {
      headers: { "Idempotency-Key": crypto.randomUUID() },
    }).then((r) => r.data),
  cancelTransfer: (id: string) =>
    apiClient.post<TransferDetail>(`/api/v1/transfers/${id}/cancel`).then((r) => r.data),

  stockCounts: (params: { status?: StockCountStatus; warehouseId?: string } = {}) =>
    apiClient.get<StockCountSummary[]>("/api/v1/stock-counts", { params }).then((r) => r.data),
  stockCount: (id: string) => apiClient.get<StockCountDetail>(`/api/v1/stock-counts/${id}`).then((r) => r.data),
  createStockCount: (input: CreateStockCountInput) =>
    apiClient.post<StockCountDetail>("/api/v1/stock-counts", input, {
      headers: { "Idempotency-Key": crypto.randomUUID() },
    }).then((r) => r.data),
  recordStockCountLines: (id: string, lines: RecordCountLineInput[]) =>
    apiClient.put<StockCountDetail>(`/api/v1/stock-counts/${id}/lines`, { lines }, {
      headers: { "Idempotency-Key": crypto.randomUUID() },
    }).then((r) => r.data),
  submitStockCount: (id: string) =>
    apiClient.post<StockCountDetail>(`/api/v1/stock-counts/${id}/submit`).then((r) => r.data),
  approveStockCount: (id: string, note?: string) =>
    apiClient.post<StockCountDetail>(`/api/v1/stock-counts/${id}/approve`, { note }, {
      headers: { "Idempotency-Key": crypto.randomUUID() },
    }).then((r) => r.data),
  rejectStockCount: (id: string, note?: string) =>
    apiClient.post<StockCountDetail>(`/api/v1/stock-counts/${id}/reject`, { note }).then((r) => r.data),
  cancelStockCount: (id: string) =>
    apiClient.post<StockCountDetail>(`/api/v1/stock-counts/${id}/cancel`).then((r) => r.data),
};
