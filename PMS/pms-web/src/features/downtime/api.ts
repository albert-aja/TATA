import { apiClient } from "../../lib/apiClient";
import type { DowntimeCategory, DowntimeCategoryInput, DowntimeEvent, StartDowntimeInput, StopDowntimeInput } from "./types";

export const downtimeApi = {
  categories: (active?: boolean) =>
    apiClient.get<DowntimeCategory[]>("/api/v1/downtime-categories", { params: active === undefined ? {} : { active } }).then((r) => r.data),
  createCategory: (input: DowntimeCategoryInput) =>
    apiClient.post<DowntimeCategory>("/api/v1/downtime-categories", input).then((r) => r.data),
  events: (params: { factoryId?: string; workstationId?: string; woId?: string; openOnly?: boolean; page?: number; size?: number } = {}) =>
    apiClient.get<DowntimeEvent[]>("/api/v1/downtime-events", { params }).then((r) => r.data),
  start: (key: string, input: StartDowntimeInput) =>
    apiClient.post<DowntimeEvent>("/api/v1/downtime-events/start", input, { headers: { "Idempotency-Key": key } }).then((r) => r.data),
  stop: (id: string, key: string, input: StopDowntimeInput = {}) =>
    apiClient.post<DowntimeEvent>(`/api/v1/downtime-events/${id}/stop`, input, { headers: { "Idempotency-Key": key } }).then((r) => r.data),
};
