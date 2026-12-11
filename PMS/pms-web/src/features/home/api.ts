import { apiClient } from "../../lib/apiClient";

export interface IdOnly { id: string }

export const homeApi = {
  factories: () => apiClient.get<IdOnly[]>("/api/v1/factories").then((r) => r.data),
  warehouses: () => apiClient.get<IdOnly[]>("/api/v1/warehouses").then((r) => r.data),
};
