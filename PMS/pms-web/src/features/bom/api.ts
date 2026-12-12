import { apiClient } from "../../lib/apiClient";
import type { Bom, BomContentInput, BomDiff, BomListParams, BomSummary, BomVersion } from "./types";

const base = "/api/v1/boms";

export const bomApi = {
  list: (params: BomListParams = {}) => apiClient.get<BomSummary[]>(base, { params }).then((r) => r.data),
  get: (id: string) => apiClient.get<Bom>(`${base}/${id}`).then((r) => r.data),
  version: (id: string, no: number) => apiClient.get<BomVersion>(`${base}/${id}/versions/${no}`).then((r) => r.data),
  diff: (id: string, from: number, to: number) => apiClient.get<BomDiff>(`${base}/${id}/diff`, { params: { from, to } }).then((r) => r.data),
  create: (itemId: string, content: BomContentInput) => apiClient.post<BomVersion>(base, { itemId, content }).then((r) => r.data),
  newVersion: (id: string) => apiClient.post<BomVersion>(`${base}/${id}/versions`).then((r) => r.data),
  update: (id: string, no: number, content: BomContentInput) => apiClient.put<BomVersion>(`${base}/${id}/versions/${no}`, content).then((r) => r.data),
  discard: (id: string, no: number) => apiClient.delete(`${base}/${id}/versions/${no}`).then(() => undefined),
  submit: (id: string, no: number) => apiClient.post<BomVersion>(`${base}/${id}/versions/${no}/submit`).then((r) => r.data),
  approve: (id: string, no: number, note?: string) => apiClient.post<BomVersion>(`${base}/${id}/versions/${no}/approve`, { note }).then((r) => r.data),
  reject: (id: string, no: number, note: string) => apiClient.post<BomVersion>(`${base}/${id}/versions/${no}/reject`, { note }).then((r) => r.data),
  retire: (id: string, no: number, note?: string) => apiClient.post<BomVersion>(`${base}/${id}/versions/${no}/retire`, { note }).then((r) => r.data),
};
