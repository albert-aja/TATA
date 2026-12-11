import { apiClient } from "../../lib/apiClient";

export interface Role { id: string; code: string; name: string; permissions: string[] }

export const rolesApi = {
  list: () => apiClient.get<Role[]>("/api/v1/roles").then((r) => r.data),
};
