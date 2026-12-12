import { apiClient } from "../../lib/apiClient";
import type { Bin, BinInput, Factory, FactoryInput, LegalEntity, LegalEntityInput, Warehouse, WarehouseInput } from "./types";

export const orgApi = {
  legalEntities: () => apiClient.get<LegalEntity[]>("/api/v1/legal-entities").then((r) => r.data),
  createLegalEntity: (input: LegalEntityInput) => apiClient.post<LegalEntity>("/api/v1/legal-entities", input).then((r) => r.data),
  factories: () => apiClient.get<Factory[]>("/api/v1/factories").then((r) => r.data),
  factory: (id: string) => apiClient.get<Factory>(`/api/v1/factories/${id}`).then((r) => r.data),
  createFactory: (input: FactoryInput) => apiClient.post<Factory>("/api/v1/factories", input).then((r) => r.data),
  warehouses: () => apiClient.get<Warehouse[]>("/api/v1/warehouses").then((r) => r.data),
  bins: (warehouseId: string) => apiClient.get<Bin[]>(`/api/v1/warehouses/${warehouseId}/bins`).then((r) => r.data),
  createBin: (warehouseId: string, input: BinInput) => apiClient.post<Bin>(`/api/v1/warehouses/${warehouseId}/bins`, input).then((r) => r.data),
  warehousesOfFactory: (id: string) => apiClient.get<Warehouse[]>(`/api/v1/factories/${id}/warehouses`).then((r) => r.data),
  createWarehouse: (factoryId: string, input: WarehouseInput) =>
    apiClient.post<Warehouse>(`/api/v1/factories/${factoryId}/warehouses`, input).then((r) => r.data),
};
