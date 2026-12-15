import { apiClient } from "../../lib/apiClient";
import type { IntegrationPartner, OutboxEventSummary, PartnerInput, ShipmentReconciliation } from "./types";

export const integrationApi = {
  partners: () =>
    apiClient.get<IntegrationPartner[]>("/api/v1/integration/partners").then((r) => r.data),
  createPartner: (input: PartnerInput) =>
    apiClient.post<IntegrationPartner>("/api/v1/integration/partners", input).then((r) => r.data),
  updatePartner: (id: string, input: PartnerInput) =>
    apiClient.put<IntegrationPartner>(`/api/v1/integration/partners/${id}`, input).then((r) => r.data),
  outbox: (params: { status?: string; eventType?: string; limit?: number } = {}) =>
    apiClient.get<OutboxEventSummary[]>("/api/v1/integration/outbox", { params }).then((r) => r.data),
  replayOutbox: (id: string) =>
    apiClient.post<OutboxEventSummary>(`/api/v1/integration/outbox/${id}/replay`).then((r) => r.data),
  reconciliations: (params: { status?: string; limit?: number } = {}) =>
    apiClient.get<ShipmentReconciliation[]>("/api/v1/integration/reconciliations", { params }).then((r) => r.data),
  resolveReconciliation: (id: string, resolutionNote: string) =>
    apiClient.post<ShipmentReconciliation>(`/api/v1/integration/reconciliations/${id}/resolve`, { resolutionNote }).then((r) => r.data),
};
