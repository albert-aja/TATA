import { apiClient } from "../../lib/apiClient";
import type {
  LabelPayload, Pallet, PalletContentInput, PalletInput, PalletListParams, PalletSummary, PutawayListParams, PutawaySummary, PutawayTask,
} from "./types";

const keyed = (key?: string) => (key ? { headers: { "Idempotency-Key": key } } : undefined);

export const palletsApi = {
  pallets: (params: PalletListParams = {}) => apiClient.get<PalletSummary[]>("/api/v1/pallets", { params }).then((r) => r.data),
  pallet: (id: string) => apiClient.get<Pallet>(`/api/v1/pallets/${id}`).then((r) => r.data),
  createPallet: (input: PalletInput, key?: string) => apiClient.post<Pallet>("/api/v1/pallets", input, keyed(key)).then((r) => r.data),
  replaceContents: (id: string, lines: PalletContentInput[]) => apiClient.put<Pallet>(`/api/v1/pallets/${id}/contents`, { lines }).then((r) => r.data),
  closePallet: (id: string) => apiClient.post<Pallet>(`/api/v1/pallets/${id}/close`).then((r) => r.data),
  reopenPallet: (id: string) => apiClient.post<Pallet>(`/api/v1/pallets/${id}/reopen`).then((r) => r.data),
  printLabel: (id: string, copies: number, key?: string) => apiClient.post<LabelPayload>(`/api/v1/pallets/${id}/labels`, { copies }, keyed(key)).then((r) => r.data),

  putawayTasks: (params: PutawayListParams = {}) => apiClient.get<PutawaySummary[]>("/api/v1/putaway-tasks", { params }).then((r) => r.data),
  putawayTask: (id: string) => apiClient.get<PutawayTask>(`/api/v1/putaway-tasks/${id}`).then((r) => r.data),
  createPutaway: (input: { palletId: string; toBinId: string }, key?: string) => apiClient.post<PutawayTask>("/api/v1/putaway-tasks", input, keyed(key)).then((r) => r.data),
  cancelPutaway: (id: string) => apiClient.post<PutawayTask>(`/api/v1/putaway-tasks/${id}/cancel`).then((r) => r.data),
  /** Moves stock, so the API requires a client-generated Idempotency-Key; pass the same key when retrying the same attempt. */
  completePutaway: (id: string, key: string = crypto.randomUUID()) => apiClient.post<PutawayTask>(`/api/v1/putaway-tasks/${id}/complete`, undefined, keyed(key)).then((r) => r.data),
};
