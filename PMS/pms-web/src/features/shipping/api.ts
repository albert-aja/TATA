import { apiClient } from "../../lib/apiClient";
import type { ShipToParty, ShipToPartyInput, ShipmentCreateInput, ShipmentDetail, ShipmentSummary } from "./types";

export const shippingApi = {
  parties: (params: { activeOnly?: boolean; type?: string } = {}) =>
    apiClient.get<ShipToParty[]>("/api/v1/ship-to-parties", { params }).then((r) => r.data),
  createParty: (input: ShipToPartyInput) =>
    apiClient.post<ShipToParty>("/api/v1/ship-to-parties", input).then((r) => r.data),
  updateParty: (id: string, input: ShipToPartyInput) =>
    apiClient.put<ShipToParty>(`/api/v1/ship-to-parties/${id}`, input).then((r) => r.data),
  setPartyActive: (id: string, active: boolean) =>
    apiClient.patch<ShipToParty>(`/api/v1/ship-to-parties/${id}/active`, { active }).then((r) => r.data),

  shipments: (params: { factoryId?: string; warehouseId?: string; status?: string; transferType?: string } = {}) =>
    apiClient.get<ShipmentSummary[]>("/api/v1/shipments", { params }).then((r) => r.data),
  shipment: (id: string) =>
    apiClient.get<ShipmentDetail>(`/api/v1/shipments/${id}`).then((r) => r.data),
  createShipment: (input: ShipmentCreateInput, key?: string) =>
    apiClient.post<ShipmentDetail>("/api/v1/shipments", input, key ? { headers: { "Idempotency-Key": key } } : undefined).then((r) => r.data),
  pick: (id: string) => apiClient.post<ShipmentDetail>(`/api/v1/shipments/${id}/pick`).then((r) => r.data),
  stage: (id: string) => apiClient.post<ShipmentDetail>(`/api/v1/shipments/${id}/stage`).then((r) => r.data),
  load: (id: string, input?: { carrierRef?: string; vehicleRef?: string }) =>
    apiClient.post<ShipmentDetail>(`/api/v1/shipments/${id}/load`, input ?? {}).then((r) => r.data),
  dispatch: (id: string, key: string) =>
    apiClient.post<ShipmentDetail>(`/api/v1/shipments/${id}/dispatch`, undefined, { headers: { "Idempotency-Key": key } }).then((r) => r.data),
  acknowledgeIntercompany: (id: string, note?: string) =>
    apiClient.post<ShipmentDetail>(`/api/v1/shipments/${id}/acknowledge-intercompany`, note ? { note } : {}).then((r) => r.data),
  confirmReceipt: (id: string, lines: Array<{ lineId: string; receivedQtyBase: number; serials?: string[] }>, key: string) =>
    apiClient.post<ShipmentDetail>(`/api/v1/shipments/${id}/confirm-receipt`, { lines }, { headers: { "Idempotency-Key": key } }).then((r) => r.data),
  close: (id: string) => apiClient.post<ShipmentDetail>(`/api/v1/shipments/${id}/close`).then((r) => r.data),
  cancel: (id: string) => apiClient.post<ShipmentDetail>(`/api/v1/shipments/${id}/cancel`).then((r) => r.data),
};
