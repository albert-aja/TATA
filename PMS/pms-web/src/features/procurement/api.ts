import { apiClient } from "../../lib/apiClient";
import type {
  PoInput, PoListParams, PoReceiving, PoSummary, PurchaseOrder, Receipt, ReceiptInput, ReceiptListParams, ReceiptSummary,
  Supplier, SupplierInput, SupplierReturn, SupplierReturnInput, SupplierReturnSummary, SupplierUpdate,
} from "./types";

export const procurementApi = {
  suppliers: (active?: boolean) => apiClient.get<Supplier[]>("/api/v1/suppliers", { params: active === undefined ? {} : { active } }).then((r) => r.data),
  createSupplier: (input: SupplierInput) => apiClient.post<Supplier>("/api/v1/suppliers", input).then((r) => r.data),
  updateSupplier: (id: string, input: SupplierUpdate) => apiClient.put<Supplier>(`/api/v1/suppliers/${id}`, input).then((r) => r.data),
  setSupplierActive: (id: string, active: boolean) => apiClient.post<Supplier>(`/api/v1/suppliers/${id}/${active ? "activate" : "deactivate"}`).then((r) => r.data),

  purchaseOrders: (params: PoListParams = {}) => apiClient.get<PoSummary[]>("/api/v1/purchase-orders", { params }).then((r) => r.data),
  purchaseOrder: (id: string) => apiClient.get<PurchaseOrder>(`/api/v1/purchase-orders/${id}`).then((r) => r.data),
  createPo: (input: PoInput) => apiClient.post<PurchaseOrder>("/api/v1/purchase-orders", input).then((r) => r.data),
  updatePo: (id: string, input: PoInput) => apiClient.put<PurchaseOrder>(`/api/v1/purchase-orders/${id}`, input).then((r) => r.data),
  poSubmit: (id: string) => apiClient.post<PurchaseOrder>(`/api/v1/purchase-orders/${id}/submit`).then((r) => r.data),
  poApprove: (id: string, note?: string) => apiClient.post<PurchaseOrder>(`/api/v1/purchase-orders/${id}/approve`, { note }).then((r) => r.data),
  poReject: (id: string, note: string) => apiClient.post<PurchaseOrder>(`/api/v1/purchase-orders/${id}/reject`, { note }).then((r) => r.data),
  poCancel: (id: string) => apiClient.post<PurchaseOrder>(`/api/v1/purchase-orders/${id}/cancel`).then((r) => r.data),
  poClose: (id: string) => apiClient.post<PurchaseOrder>(`/api/v1/purchase-orders/${id}/close`).then((r) => r.data),

  poForReceiving: (poId: string) => apiClient.get<PoReceiving>("/api/v1/goods-receipts/po-lines", { params: { poId } }).then((r) => r.data),
  receipts: (params: ReceiptListParams = {}) => apiClient.get<ReceiptSummary[]>("/api/v1/goods-receipts", { params }).then((r) => r.data),
  receipt: (id: string) => apiClient.get<Receipt>(`/api/v1/goods-receipts/${id}`).then((r) => r.data),
  createReceipt: (input: ReceiptInput) => apiClient.post<Receipt>("/api/v1/goods-receipts", input).then((r) => r.data),
  updateReceipt: (id: string, input: ReceiptInput) => apiClient.put<Receipt>(`/api/v1/goods-receipts/${id}`, input).then((r) => r.data),
  /** Posting changes stock, so the API requires a client-generated Idempotency-Key; pass the same key when retrying the same attempt. */
  postReceipt: (id: string, idempotencyKey: string = crypto.randomUUID()) =>
    apiClient.post<Receipt>(`/api/v1/goods-receipts/${id}/post`, undefined, { headers: { "Idempotency-Key": idempotencyKey } }).then((r) => r.data),
  cancelReceipt: (id: string) => apiClient.post<Receipt>(`/api/v1/goods-receipts/${id}/cancel`).then((r) => r.data),

  supplierReturns: (params: { factoryId?: string; warehouseId?: string; supplierId?: string; status?: string } = {}) =>
    apiClient.get<SupplierReturnSummary[]>("/api/v1/supplier-returns", { params }).then((r) => r.data),
  supplierReturn: (id: string) => apiClient.get<SupplierReturn>(`/api/v1/supplier-returns/${id}`).then((r) => r.data),
  createSupplierReturn: (input: SupplierReturnInput, key: string = crypto.randomUUID()) =>
    apiClient.post<SupplierReturn>("/api/v1/supplier-returns", input, { headers: { "Idempotency-Key": key } }).then((r) => r.data),
  submitSupplierReturn: (id: string) => apiClient.post<SupplierReturn>(`/api/v1/supplier-returns/${id}/submit`).then((r) => r.data),
  approveSupplierReturn: (id: string, note?: string) =>
    apiClient.post<SupplierReturn>(`/api/v1/supplier-returns/${id}/approve`, { note }).then((r) => r.data),
  rejectSupplierReturn: (id: string, reason: string) =>
    apiClient.post<SupplierReturn>(`/api/v1/supplier-returns/${id}/reject`, { reason }).then((r) => r.data),
  cancelSupplierReturn: (id: string, reason: string) =>
    apiClient.post<SupplierReturn>(`/api/v1/supplier-returns/${id}/cancel`, { reason }).then((r) => r.data),
  dispatchSupplierReturn: (id: string, key: string = crypto.randomUUID()) =>
    apiClient.post<SupplierReturn>(`/api/v1/supplier-returns/${id}/dispatch`, undefined, { headers: { "Idempotency-Key": key } }).then((r) => r.data),
  closeSupplierReturn: (id: string) => apiClient.post<SupplierReturn>(`/api/v1/supplier-returns/${id}/close`).then((r) => r.data),
};
