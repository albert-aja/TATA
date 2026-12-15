import { apiClient } from "../../lib/apiClient";
import type {
  CreateLocationLinkInput,
  CreateProductLinkInput,
  InboundShipmentDetailDto,
  InboundShipmentSummaryDto,
  LocationLinkDto,
  OutboxEventDto,
  PartnerDto,
  ProductLinkDto,
  ReceiveInboundShipmentInput,
  UpsertPartnerInput,
} from "./types";

const BASE = "/api/v1/pms-integration";

export const pmsIntegrationApi = {
  listInboundShipments: (params?: { storeId?: string; status?: string }) =>
    apiClient.get<InboundShipmentSummaryDto[]>(`${BASE}/inbound-shipments`, { params }).then((r) => r.data),

  getInboundShipment: (id: string) =>
    apiClient.get<InboundShipmentDetailDto>(`${BASE}/inbound-shipments/${id}`).then((r) => r.data),

  remapInboundShipment: (id: string) =>
    apiClient.post(`${BASE}/inbound-shipments/${id}/remap`).then((r) => r.data),

  receiveInboundShipment: (id: string, input: ReceiveInboundShipmentInput) =>
    apiClient.post<InboundShipmentDetailDto>(`${BASE}/inbound-shipments/${id}/receive`, input).then((r) => r.data),

  rejectInboundShipment: (id: string, reason: string, notes?: string) =>
    apiClient.post<InboundShipmentDetailDto>(`${BASE}/inbound-shipments/${id}/reject`, { reason, notes }).then((r) => r.data),

  listProductLinks: () =>
    apiClient.get<ProductLinkDto[]>(`${BASE}/product-links`).then((r) => r.data),

  createProductLink: (input: CreateProductLinkInput) =>
    apiClient.post<ProductLinkDto>(`${BASE}/product-links`, input).then((r) => r.data),

  toggleProductLink: (id: string, active: boolean) =>
    apiClient.put(`${BASE}/product-links/${id}/active`, null, { params: { active } }),

  listLocationLinks: () =>
    apiClient.get<LocationLinkDto[]>(`${BASE}/location-links`).then((r) => r.data),

  createLocationLink: (input: CreateLocationLinkInput) =>
    apiClient.post<LocationLinkDto>(`${BASE}/location-links`, input).then((r) => r.data),

  toggleLocationLink: (id: string, active: boolean) =>
    apiClient.put(`${BASE}/location-links/${id}/active`, null, { params: { active } }),

  listPartners: () =>
    apiClient.get<PartnerDto[]>(`${BASE}/partners`).then((r) => r.data),

  upsertPartner: (input: UpsertPartnerInput) =>
    apiClient.post<PartnerDto>(`${BASE}/partners`, input).then((r) => r.data),

  setPartnerEnabled: (id: string, enabled: boolean) =>
    apiClient.put<PartnerDto>(`${BASE}/partners/${id}/enabled`, null, { params: { enabled } }).then((r) => r.data),

  listOutbox: (status?: string) =>
    apiClient.get<OutboxEventDto[]>(`${BASE}/outbox`, { params: { status } }).then((r) => r.data),

  replayOutbox: (id: string) =>
    apiClient.post<OutboxEventDto>(`${BASE}/outbox/${id}/replay`).then((r) => r.data),
};
